package com.lattice.core.data.repository

import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class PersonPhotoRepositoryTest {
    private val store = InMemoryPhotoStore()
    private val f = RepoFixture()
    private val clock = FixedAppClock(NOON)
    private val journal = JournalRepository(f.db, clock, store)
    private val people = PeopleRepository(f.db, journal, clock)
    private val photos = PersonPhotoRepository(f.db, journal, store)

    private val crop = SquareCrop(0.1f, 0.0f, 0.8f)
    private val jpeg = byteArrayOf(1, 2, 3)

    private suspend fun person(name: String = "Sam", handle: String = "sam"): Long = ok(people.create(name, handle))

    private suspend fun nameOf(personId: Long): String? = photos.photos.first()[personId]?.fileName

    @Test fun setShowsInPhotos() = runTest {
        val id = person()
        ok(photos.set(id, jpeg, crop))
        val ref = assertNotNull(photos.photos.first()[id])
        assertNotNull(store.read(ref.fileName, PhotoVariant.FULL))
        assertEquals(1, ok(photos.count()))
    }

    @Test fun replacingDeletesOnlyTheOldFile() = runTest {
        val id = person()
        val other = person("Alex", "alex")
        ok(photos.set(id, jpeg, crop))
        ok(photos.set(other, jpeg, crop))
        val old = nameOf(id)!!
        val othersName = nameOf(other)!!
        ok(photos.set(id, byteArrayOf(9), crop))
        val now = nameOf(id)!!
        assertTrue(now != old)
        assertEquals(listOf(old), store.deleted)
        assertNotNull(store.read(now, PhotoVariant.FULL))
        assertNotNull(store.read(othersName, PhotoVariant.FULL))
        assertEquals(othersName, nameOf(other))
    }

    @Test fun removingDeletesTheFile() = runTest {
        val id = person()
        ok(photos.set(id, jpeg, crop))
        val name = nameOf(id)!!
        ok(photos.remove(id))
        assertNull(nameOf(id))
        assertEquals(listOf(name), store.deleted)
        assertEquals(0, ok(photos.count()))
    }

    @Test fun removingWhenThereIsNoPhotoIsFine() = runTest {
        val id = person()
        ok(photos.remove(id))
        assertTrue(store.deleted.isEmpty())
    }

    @Test fun deletingAPersonDeletesTheirFile() = runTest {
        val id = person()
        val other = person("Alex", "alex")
        ok(photos.set(id, jpeg, crop))
        ok(photos.set(other, jpeg, crop))
        val name = nameOf(id)!!
        ok(people.delete(id))
        assertNull(nameOf(id))
        assertEquals(listOf(name), store.deleted)
        assertNotNull(nameOf(other))
    }

    @Test fun settingForAMissingPersonKeepsNoFile() = runTest {
        val result = photos.set(404L, jpeg, crop)
        assertIs<DataResult.Error>(result)
        assertIs<AppError.DatabaseError.NotFound>(result.throwable)
        assertTrue(photos.photos.first().isEmpty())
        assertEquals(0, ok(photos.count()))
        // The file the store wrote for the attempt is gone again.
        assertEquals(1, store.deleted.size)
        assertEquals(false, store.exists(store.deleted.single()))
    }

    @Test fun deletingAnEntryLeavesPeoplesPhotos() = runTest {
        val id = person()
        ok(photos.set(id, jpeg, crop))
        val name = nameOf(id)!!
        // Nothing stops an entry's photo row from holding the same file name as a person's (the
        // unique indexes are per table), so the entry's clean-up must still see the person's row.
        val entry = ok(journal.saveEntry(null, EntryDraft("text", null, NOON, listOf(PhotoRef(name, 10, 10)))))
        ok(journal.delete(entry))
        assertTrue(store.deleted.isEmpty(), "a person's photo file was deleted with an entry")
        assertNotNull(store.read(name, PhotoVariant.FULL))
        assertEquals(name, nameOf(id))
    }

    @Test fun aPersonsFileCountsAsInUse() = runTest {
        val id = person()
        ok(photos.set(id, jpeg, crop))
        val name = nameOf(id)!!
        // The one list the sweep, import recovery and the clean-up all ask.
        assertEquals(setOf(name), com.lattice.core.data.backup.BackupRepository(f.db, clock).photoFileNames())
    }

    @Test fun aRefusedPhotoChangesNothing() = runTest {
        val id = person()
        ok(photos.set(id, jpeg, crop))
        val name = nameOf(id)!!
        store.fail = true
        assertIs<DataResult.Error>(photos.set(id, byteArrayOf(9), crop))
        assertEquals(name, nameOf(id))
        assertNotNull(store.read(name, PhotoVariant.FULL))
        assertTrue(store.deleted.isEmpty())
    }

    @Test fun renamingAPersonKeepsTheirPhoto() = runTest {
        val id = person()
        ok(photos.set(id, jpeg, crop))
        val name = nameOf(id)!!
        ok(people.rename(id, "Samantha", "samantha"))
        assertEquals(name, nameOf(id))
        assertTrue(store.deleted.isEmpty())
    }

    @Test fun anArchivedPersonKeepsTheirPhoto() = runTest {
        val id = person()
        ok(photos.set(id, jpeg, crop))
        ok(people.setArchived(id, true))
        assertNotNull(nameOf(id))
    }

    @Test fun thePreviewComesFromTheStore() = runTest {
        val preview = ok(photos.preview(jpeg))
        assertTrue(preview.width > 0 && preview.height > 0)
        store.fail = true
        assertIs<DataResult.Error>(photos.preview(jpeg))
    }
}
