package com.lattice.core.data.repository

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.entities.PersonPhotoEntity
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoPreview
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.getOrThrow
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The one writer of `person_photos`: one photo per person. It shares the journal's photo lock and
 * clean-up, so a file is deleted only once no row (an entry's or a person's) names it.
 */
@MustUseReturnValues
class PersonPhotoRepository(
    private val db: LatticeDatabase,
    private val journal: JournalRepository,
    private val photoStore: PhotoStore,
) {
    private val dao = db.photoDao()
    private val peopleDao = db.peopleDao()

    /** Every person's photo by person id, live. */
    val photos: Flow<Map<Long, PhotoRef>> = dao.personPhotos().map { rows ->
        rows.associate { it.personId to PhotoRef(it.fileName, it.width, it.height) }
    }

    /** [bytes] turned upright and shrunk, to choose a crop on; nothing is stored. */
    suspend fun preview(bytes: ByteArray): DataResult<PhotoPreview> = photoStore.preview(bytes)

    /**
     * Makes [crop] of [bytes] the person's photo. The new file is stored first; then, in one
     * transaction under the photo lock, the person is checked, the old name read and the row
     * switched. The old file goes after the commit. If the transaction fails (the person is gone,
     * say), the new file is deleted.
     */
    suspend fun set(personId: Long, bytes: ByteArray, crop: SquareCrop): DataResult<Unit> = dataCall {
        val stored = photoStore.addSquare(bytes, crop).getOrThrow()
        val old = try {
            journalPhotoLock.withLock {
                db.writeTransaction {
                    if (peopleDao.getPerson(personId) == null) throw AppError.DatabaseError.NotFound()
                    val old = dao.personPhoto(personId)?.fileName
                    dao.putPersonPhoto(PersonPhotoEntity(personId, stored.fileName, stored.width, stored.height))
                    old
                }
            }
        } catch (e: Throwable) {
            // Cancelled or failed: the file was never named by a row.
            withContext(NonCancellable) { journal.deleteFilesQuietly(listOf(stored.fileName)) }
            throw e
        }
        if (old != null) journal.deleteFilesQuietly(listOf(old))
    }

    /** Removes the person's photo, row and then file. Nothing happens when they have none. */
    suspend fun remove(personId: Long): DataResult<Unit> = dataCall {
        val old = journalPhotoLock.withLock {
            db.writeTransaction {
                val old = dao.personPhoto(personId)?.fileName
                dao.deletePersonPhoto(personId)
                old
            }
        }
        if (old != null) journal.deleteFilesQuietly(listOf(old))
    }

    /** How many people have a photo. */
    suspend fun count(): DataResult<Int> = dataCall { dao.personPhotoCount() }
}
