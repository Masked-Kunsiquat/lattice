package com.lattice.core.data.repository

import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull

class JournalPhotosTest {
    private val store = InMemoryPhotoStore()
    private val f = RepoFixture()
    private val journal = JournalRepository(f.db, FixedAppClock(NOON), store)

    private fun ref(name: String) = PhotoRef(name, 100, 80)
    private fun draft(vararg names: String) = EntryDraft("text", null, NOON, names.map(::ref))

    @Test fun savedPhotosComeBackInOrder() = runTest {
        val id = ok(journal.saveEntry(null, draft("b", "a")))
        assertEquals(listOf("b", "a"), journal.item(id).first()!!.photos.map { it.fileName })
    }

    @Test fun removingAPhotoOnEditDeletesItsFileAfterCommit() = runTest {
        val id = ok(journal.saveEntry(null, draft("a", "b")))
        ok(journal.saveEntry(id, draft("b")))
        assertEquals(listOf("a"), store.deleted)
        assertEquals(listOf("b"), journal.item(id).first()!!.photos.map { it.fileName })
    }

    @Test fun aTextOnlyEditKeepsThePhotos() = runTest {
        val id = ok(journal.saveEntry(null, draft("a", "b")))
        // A draft without a photo list (photos = null) keeps the entry's photos and their files.
        ok(journal.saveEntry(id, EntryDraft("edited", null, NOON)))
        val item = journal.item(id).first()!!
        assertEquals("edited", item.text)
        assertEquals(listOf("a", "b"), item.photos.map { it.fileName })
        assertTrue(store.deleted.isEmpty())
    }

    @Test fun anEmptyPhotoListRemovesEveryPhoto() = runTest {
        val id = ok(journal.saveEntry(null, draft("a", "b")))
        ok(journal.saveEntry(id, draft()))
        assertTrue(journal.item(id).first()!!.photos.isEmpty())
        assertEquals(setOf("a", "b"), store.deleted.toSet())
    }

    @Test fun aCheckInWithoutAPhotoListHasNoPhotos() = runTest {
        val id = ok(journal.saveCheckIn(CheckInDraft(Mood(0.0, 0.0), emptyList(), emptyList(), "n")))
        assertTrue(journal.item(id).first()!!.photos.isEmpty())
    }

    @Test fun aSaveWaitsWhileAnotherSaveDeletesItsFiles() = runBlocking {
        val first = ok(journal.saveEntry(null, draft("p")))
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        store.deleteHook = {
            entered.complete(Unit)
            gate.await()
        }
        // A removes p: after its commit it looks p up and deletes it; that delete is held.
        val a = async(Dispatchers.Default) { journal.saveEntry(first, draft()) }
        entered.await()
        store.deleteHook = null
        // B writes photo rows: it must not commit between A's lookup and A's delete.
        val b = async(Dispatchers.Default) { journal.saveEntry(null, draft("q")) }
        assertNull(withTimeoutOrNull(300) { b.await() }, "B committed while A was deleting files")
        gate.complete(Unit)
        ok(a.await())
        ok(b.await())
        assertEquals(listOf("p"), store.deleted)
    }

    @Test fun deletingAnEntryDeletesItsPhotoFilesAfterCommit() = runTest {
        val id = ok(journal.saveEntry(null, draft("a", "b")))
        ok(journal.delete(id))
        assertEquals(setOf("a", "b"), store.deleted.toSet())
        val before = store.deleted
        val missing = journal.delete(9999)
        assertIs<DataResult.Error>(missing)
        assertIs<AppError.DatabaseError.NotFound>(missing.throwable)
        assertEquals(before, store.deleted)
    }

    @Test fun aCheckInKeepsPhotosWithoutANote() = runTest {
        val id = ok(journal.saveCheckIn(CheckInDraft(Mood(0.0, 0.0), emptyList(), emptyList(), "", listOf(ref("a")))))
        assertEquals(1, journal.item(id).first()!!.photos.size)
    }

    @Test fun aFailedSaveDeletesNothing() = runTest {
        ok(journal.saveEntry(null, draft("a")))
        val second = ok(journal.saveEntry(null, draft("b")))
        // Moving "a" onto the second entry collides with the first entry's row on file_name.
        val result = journal.saveEntry(second, draft("a"))
        assertIs<DataResult.Error>(result)
        assertTrue(store.deleted.isEmpty())
        assertEquals(listOf("b"), journal.item(second).first()!!.photos.map { it.fileName })
        assertEquals(2, ok(journal.photoCount()))
    }
}
