package com.lattice.features.journal.form

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.mood.Face
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.features.journal.english
import com.lattice.features.journal.photos.STAGED_PHOTOS_KEY
import com.lattice.features.journal.photos.toSaved
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first

/** The form's photos (`PhotoStaging`): added in order, back after a recreation, never lost to a restore. */
class EntryFormPhotosTest : EntryFormTest() {
    private fun EntryFormViewModel.withPhotos(n: Int) = until { it.photos.size == n && !it.addingPhotos }

    private fun staged(photos: List<PhotoRef>) = SavedStateHandle(mapOf(STAGED_PHOTOS_KEY to photos.toSaved()))

    @Test fun pickedPhotosSaveInOrder() {
        val vm = form()
        val slow = CompletableDeferred<Unit>()
        vm.addPhotos(
            listOf({
                slow.await()
                byteArrayOf(1)
            }),
        )
        assertTrue(vm.until { it.addingPhotos }.changed, "leaving asks while they are added")
        // Picked while the first is stored: they wait their turn.
        vm.addPhotos(listOf(source(2), source(3)))
        slow.complete(Unit)
        val s = vm.withPhotos(3)
        assertEquals(listOf<Byte>(1, 2, 3), s.photos.map { await { store.read(it.fileName, PhotoVariant.THUMB) }!!.single() })
        assertTrue(vm.saveAndWait().saved)
        assertEquals(s.photos, entries().single().photos)
    }

    @Test fun aBadPhotoSaysSoAndTheOthersStay() {
        val vm = form()
        vm.addPhotos(listOf(source(1), { error("gone") }, source(3)))
        val s = vm.until { it.error != null }
        assertEquals("This photo can't be added.", s.error.english())
        assertEquals(2, s.photos.size)
    }

    @Test fun photosAndTheirRemovalSurviveARecreation() {
        val handle = SavedStateHandle()
        val first = form(handle = handle)
        first.addPhotos(listOf(source(1), source(2), source(3)))
        val (a, b, c) = first.withPhotos(3).photos
        first.removePhoto(a.fileName)
        assertEquals(listOf(b, c), first.withPhotos(2).photos)
        assertTrue(store.deleted.isEmpty(), "only the draft lets go of it")
        // One whose file is gone meanwhile (swept) is dropped by the restore, and the shorter list is kept again.
        await { store.delete(listOf(b.fileName)) }
        assertEquals(listOf(c), form(handle = handle).withPhotos(1).photos)
        await { handle.getStateFlow<List<String>>(STAGED_PHOTOS_KEY, emptyList()).first { it == listOf(c).toSaved() } }
    }

    @Test fun savingWaitsForTheRestoreAndPicksGoAfterIt() {
        val restored = stored(1)
        val gated = GatedExists(store)
        val vm = form(FormStart(face = Face.GOOD), staged(listOf(restored)), gated)
        vm.addPhotos(listOf(source(2)))
        val waiting = vm.until { it.addingPhotos }
        assertFalse(waiting.canSave)
        assertTrue(waiting.photos.isEmpty())
        vm.save()
        gated.gate.complete(Unit)
        val done = vm.withPhotos(2)
        assertEquals(restored, done.photos.first())
        assertTrue(vm.saveAndWait().saved)
        assertEquals(done.photos, entries().single().photos)
    }

    @Test fun photosCannotChangeOnceSaved() {
        val vm = form()
        vm.addPhotos(listOf(source(1)))
        val photo = vm.withPhotos(1).photos.single()
        assertTrue(vm.saveAndWait().saved)
        vm.addPhotos(listOf(source(2)))
        vm.removePhoto(photo.fileName)
        val after = vm.until { it.error != null }
        assertEquals(listOf(photo), after.photos)
        assertEquals("Photos can't be changed while saving.", after.error.english())
        assertFalse(after.editable)
    }

    // --- An edit ---

    @Test fun picksBeforeTheReadGoAfterTheEntrysOwn() {
        val own = stored(1)
        val added = stored(2)
        val id = saved(EntryDraft("", null, photos = listOf(own)))
        // Recreated with one more staged photo; the read stays in flight on its file check.
        val gated = GatedExists(store)
        val vm = edit(id, staged(listOf(own, added)), gated)
        vm.addPhotos(listOf(source(3)))
        assertTrue(vm.state.value.loading)
        gated.gate.complete(Unit)
        assertEquals(listOf(own, added), vm.withPhotos(3).photos.take(2))
    }

    @Test fun removingASavedPhotoDeletesItOnlyWithTheSave() {
        val own = stored(1)
        val id = saved(EntryDraft("words", null, photos = listOf(own)))
        val handle = SavedStateHandle()
        val vm = edit(id, handle)
        assertFalse(vm.withPhotos(1).changed)
        vm.removePhoto(own.fileName)
        assertTrue(vm.withPhotos(0).changed)
        // The removal sticks across a recreation too.
        val again = edit(id, handle)
        again.until { !it.loading && it.photos.isEmpty() }
        assertTrue(store.deleted.isEmpty())
        assertTrue(again.saveAndWait().saved)
        assertEquals(listOf(own.fileName), store.deleted)
    }

    /** A store whose reads and checks all fail, like a Keystore that is briefly unavailable. */
    private class Unreadable(private val inner: PhotoStore) : PhotoStore by inner {
        override suspend fun read(fileName: String, variant: PhotoVariant): ByteArray? = null
        override suspend fun exists(fileName: String): Boolean = false
    }

    @Test fun aRestoreNeverDropsPhotosTheEntryAlreadyHolds() {
        val own = listOf(stored(1), stored(2))
        val id = saved(EntryDraft("before", null, photos = own))
        val vm = edit(id, staged(own), Unreadable(store))
        assertEquals(own, vm.until { !it.loading }.photos)
        vm.setText("after")
        assertTrue(vm.saveAndWait().saved)
        assertEquals(own, item(id).photos)
        assertTrue(store.deleted.isEmpty())
    }
}
