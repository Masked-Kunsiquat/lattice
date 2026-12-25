package com.lattice.core.data.photos

import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** A photo ready to store: both encodings and the stored pixel size. */
class ProcessedPhoto(val full: ByteArray, val thumb: ByteArray, val width: Int, val height: Int)

/** Decodes, orients, shrinks and re-encodes a source image. Null means refuse it. */
fun interface PhotoProcessor {
    fun process(source: ByteArray): ProcessedPhoto?
}

/** The encrypted-file [PhotoStore]. Disk work runs on [Dispatchers.IO]. */
class AndroidPhotoStore(
    private val files: PhotoFiles,
    private val cipher: PhotoCipher,
    private val processor: PhotoProcessor,
    /** Suspends until start-up recovery has finished (`PhotoMaintenance.awaitReady`). */
    private val awaitReady: suspend () -> Unit = {},
    /**
     * True while an import's swap marker exists (an import is committing, or recovery could not
     * finish it): a photo written into `photos/` then could be moved away with the old folder.
     */
    private val hasPendingSwap: () -> Boolean = { false },
) : PhotoStore {

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun add(bytes: ByteArray): DataResult<StoredPhoto> =
        withContext(Dispatchers.IO) {
            awaitReady()
            if (hasPendingSwap()) return@withContext DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD_NOW))
            val refused = DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD))
            if (bytes.size > MAX_SOURCE_BYTES) return@withContext refused
            val name = Uuid.random().toString()
            try {
                // Null is a permanent refusal (undecodable); running out of memory is not (caught below).
                val processed = processor.process(bytes) ?: return@withContext refused
                val full = cipher.encrypt(processed.full, files.fileName(name, PhotoVariant.FULL))
                val thumb = cipher.encrypt(processed.thumb, files.fileName(name, PhotoVariant.THUMB))
                // Checked again under the folder lock: a swap that started while this photo was
                // being processed has written its marker, and must not see photos/ recreated.
                PhotoFolderLock.mutex.withLock {
                    if (hasPendingSwap()) return@withContext DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD_NOW))
                    files.dir.mkdirs()
                    files.write(files.dir, name, PhotoVariant.FULL, full)
                    files.write(files.dir, name, PhotoVariant.THUMB, thumb)
                }
                DataResult.Success(StoredPhoto(name, processed.width, processed.height, (full.size + thumb.size).toLong()))
            } catch (e: CancellationException) {
                files.delete(listOf(name))
                throw e
            } catch (e: Exception) {
                files.delete(listOf(name))
                DataResult.Error(e as? AppError ?: AppError.Unexpected(e))
            } catch (e: OutOfMemoryError) {
                // Memory may come back: not PHOTO_CANT_ADD, which the Daylio import treats as for good.
                files.delete(listOf(name))
                DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD_NOW))
            }
        }

    // Cropping arrives in the next commit; until then a square is refused as a photo it cannot take.
    override suspend fun preview(bytes: ByteArray): DataResult<PhotoPreview> =
        DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD))

    override suspend fun addSquare(bytes: ByteArray, crop: SquareCrop): DataResult<StoredPhoto> =
        DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD))

    override suspend fun read(fileName: String, variant: PhotoVariant): ByteArray? =
        withContext(Dispatchers.IO) {
            // After an interrupted swap, photos/ may be missing until start-up recovery puts it back.
            awaitReady()
            val blob = files.readBlob(fileName, variant) ?: return@withContext null
            cipher.decrypt(blob, files.fileName(fileName, variant))
        }

    override suspend fun exists(fileName: String): Boolean =
        withContext(Dispatchers.IO) {
            awaitReady()
            files.exists(fileName)
        }

    override suspend fun delete(fileNames: Collection<String>) {
        awaitReady()
        withContext(Dispatchers.IO) { files.delete(fileNames) }
    }

    private companion object {
        const val MAX_SOURCE_BYTES = 50 * 1024 * 1024
    }
}
