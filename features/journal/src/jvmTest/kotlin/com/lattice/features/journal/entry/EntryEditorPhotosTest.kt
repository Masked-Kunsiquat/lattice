package com.lattice.features.journal.entry

import androidx.lifecycle.SavedStateHandle
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.journal.TestViewModels
import com.lattice.features.journal.english
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.photos.STAGED_PHOTOS_KEY
import com.lattice.features.journal.photos.toSaved
import com.lattice.features.journal.saving.SaveMarker
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalCoroutinesApi::class)
class EntryEditorPhotosTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var store: InMemoryPhotoStore
    private val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        store = InMemoryPhotoStore()
        journal = JournalRepository(db, clock, store)
        people = PeopleRepository(db, journal, clock)
    }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun editor(handle: SavedStateHandle = SavedStateHandle(), photoStore: PhotoStore = store): EntryEditorViewModel {
        val vm = vms.track(EntryEditorViewModel(journal, people, clock, photoStore, handle, SaveMoments(journal, InMemoryReminderSettings(), clock)))
        vm.state.onEach { }.launchIn(scope)
        return vm
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun source(vararg b: Byte): suspend () -> ByteArray = { b }

    @Test fun pickedPhotosSaveInOrder() {
        val vm = editor()
        vm.load(null)
        await { vm.state.first { it.loaded } }
        vm.addPhotos(listOf(source(1), source(2), source(3)))
        val s = await { vm.state.first { it.photos.size == 3 && !it.addingPhotos } }
        vm.save()
        await { vm.state.first { it.saved } }
        val stored = await { journal.timeline().first().single() }
        assertEquals(s.photos.map { it.fileName }, stored.photos.map { it.fileName })
    }

    @Test fun removingAPhotoDropsItFromTheDraftOnly() {
        val vm = editor()
        vm.load(null)
        await { vm.state.first { it.loaded } }
        vm.addPhotos(listOf(source(1), source(2)))
        val two = await { vm.state.first { it.photos.size == 2 } }
        vm.removePhoto(two.photos[0].fileName)
        val one = await { vm.state.first { it.photos.size == 1 } }
        assertEquals(two.photos[1], one.photos.single())
        assertTrue(store.deleted.isEmpty())
    }

    @Test fun aRefusedPhotoShowsTheMessage() {
        val vm = editor()
        vm.load(null)
        await { vm.state.first { it.loaded } }
        store.fail = true
        vm.addPhotos(listOf(source(1)))
        val s = await { vm.state.first { it.error != null } }
        assertEquals("This photo can't be added.", s.error.english())
        assertTrue(s.photos.isEmpty())
        assertFalse(s.addingPhotos)
    }

    @Test fun anUnreadablePhotoShowsTheMessageAndOthersStay() {
        val vm = editor()
        vm.load(null)
        await { vm.state.first { it.loaded } }
        vm.addPhotos(listOf(source(1), { error("gone") }, source(3)))
        val s = await { vm.state.first { it.error != null && !it.addingPhotos } }
        assertEquals("This photo can't be added.", s.error.english())
        assertEquals(2, s.photos.size)
    }

    @Test fun photosAloneCanBeSaved() {
        val vm = editor()
        vm.load(null)
        await { vm.state.first { it.loaded } }
        assertFalse(vm.state.value.canSave)
        vm.addPhotos(listOf(source(1)))
        val s = await { vm.state.first { it.photos.size == 1 && !it.addingPhotos } }
        assertTrue(s.canSave)
        assertTrue(s.isDirty)
    }

    @Test fun photosSurviveRecreation() {
        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(null)
        await { first.state.first { it.loaded } }
        first.addPhotos(listOf(source(1), source(2)))
        val before = await { first.state.first { it.photos.size == 2 && !it.addingPhotos } }

        val second = editor(handle)
        second.load(null)
        val after = await { second.state.first { it.photos.size == 2 } }
        assertEquals(before.photos, after.photos)
    }

    @Test fun aMissingStagedFileIsDroppedOnRestore() {
        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(null)
        await { first.state.first { it.loaded } }
        first.addPhotos(listOf(source(1), source(2)))
        val before = await { first.state.first { it.photos.size == 2 && !it.addingPhotos } }
        await { store.delete(listOf(before.photos[0].fileName)) }

        val second = editor(handle)
        second.load(null)
        val after = await { second.state.first { it.loaded && it.photos.size == 1 } }
        assertEquals(before.photos[1], after.photos.single())
    }

    @Test fun editingKeepsSavedPhotosAndRemovalSticksAcrossRecreation() {
        val seed = editor()
        seed.load(null)
        await { seed.state.first { it.loaded } }
        seed.addPhotos(listOf(source(1)))
        await { seed.state.first { it.photos.size == 1 } }
        seed.save()
        val id = await { seed.state.first { it.savedId != null } }.savedId!!

        val handle = SavedStateHandle()
        val edit = editor(handle)
        edit.load(id)
        val loaded = await { edit.state.first { it.loaded && it.photos.size == 1 } }
        assertFalse(loaded.isDirty)
        edit.removePhoto(loaded.photos.single().fileName)
        val removed = await { edit.state.first { it.photos.isEmpty() } }
        assertTrue(removed.isDirty)

        val again = editor(handle)
        again.load(id)
        await { again.state.first { it.loaded } }
        assertTrue(again.state.value.photos.isEmpty())
    }

    /** [store], except that file checks wait for [gate]: a restore stays in flight until it opens. */
    private class GatedExists(private val inner: PhotoStore, val gate: CompletableDeferred<Unit>) : PhotoStore by inner {
        override suspend fun exists(fileName: String): Boolean {
            gate.await()
            return inner.exists(fileName)
        }
    }

    /** A draft whose staged photos are [names] (sized 100 x 80, like the in-memory store's). */
    private fun stagedHandle(vararg names: String) =
        SavedStateHandle(mapOf(STAGED_PHOTOS_KEY to names.map { PhotoRef(it, 100, 80) }.toSaved()))

    private fun stored(b: Byte): PhotoRef = await {
        val p = (store.add(byteArrayOf(b)) as DataResult.Success).data
        PhotoRef(p.fileName, p.width, p.height)
    }

    @Test fun aPhotoPickedWhileRestoringGoesAfterTheRestoredOnes() {
        val restored = stored(1)
        val gated = GatedExists(store, CompletableDeferred())
        val vm = editor(stagedHandle(restored.fileName), gated)
        vm.load(null)
        await { vm.state.first { it.loaded && it.restoringPhotos } }
        vm.addPhotos(listOf(source(2)))
        // It waits for the restore: nothing is stored yet, and Save stays off.
        vm.setText("text")
        assertTrue(vm.state.value.photos.isEmpty())
        assertFalse(vm.state.value.canSave)
        vm.save()
        assertFalse(vm.state.value.saving)

        gated.gate.complete(Unit)
        val done = await { vm.state.first { it.photos.size == 2 && !it.addingPhotos && !it.restoringPhotos } }
        assertEquals(restored, done.photos.first())
        assertTrue(done.canSave)
    }

    @Test fun aPhotoPickedBeforeTheEntryLoadsIsKept() {
        val seed = editor()
        seed.load(null)
        await { seed.state.first { it.loaded } }
        seed.addPhotos(listOf(source(1)))
        val saved = await { seed.state.first { it.photos.size == 1 && !it.addingPhotos } }.photos.single()
        seed.save()
        val id = await { seed.state.first { it.savedId != null } }.savedId!!

        // Recreated with one more staged photo; the load stays in flight on its file check.
        val staged = stored(2)
        val gated = GatedExists(store, CompletableDeferred())
        val vm = editor(stagedHandle(saved.fileName, staged.fileName), gated)
        vm.load(id)
        vm.addPhotos(listOf(source(3)))
        assertFalse(vm.state.value.loaded)
        gated.gate.complete(Unit)
        val done = await { vm.state.first { it.photos.size == 3 && !it.addingPhotos } }
        assertEquals(listOf(saved, staged), done.photos.take(2))
    }

    @Test fun aRestoreKeepsAStagedPhotoThatCannotBeReadForNow() {
        val staged = stored(1)
        val vm = editor(stagedHandle(staged.fileName), FailingReads(store))
        vm.load(null)
        val done = await { vm.state.first { it.loaded && !it.restoringPhotos } }
        assertEquals(listOf(staged), done.photos)
    }

    @Test fun picksDuringABatchAreAddedAfterIt() {
        val vm = editor()
        vm.load(null)
        await { vm.state.first { it.loaded } }
        val slow = CompletableDeferred<Unit>()
        vm.addPhotos(
            listOf({
                slow.await()
                byteArrayOf(1)
            }),
        )
        vm.addPhotos(listOf(source(2)))
        slow.complete(Unit)
        val done = await { vm.state.first { it.photos.size == 2 && !it.addingPhotos } }
        assertEquals(listOf(1.toByte(), 2.toByte()), done.photos.map { await { store.read(it.fileName, PhotoVariant.THUMB) }!!.single() })
    }

    /** While a restored save can't be checked the form is locked, so a pick waits; it must go in once the form is the owner's again. */
    @Test fun aPickWhileARestoredSaveCannotBeCheckedGoesInAfterwards() {
        val now = clock.now().toEpochMilliseconds()
        val staged = stored(1)
        val handle = stagedHandle(staged.fileName)
        handle["editor_saving"] = SaveMarker(now, "never landed".hashCode(), null, now).encode()
        await { db.useWriterConnection { it.execSQL("ALTER TABLE entries RENAME TO entries_gone") } }
        val vm = editor(handle)
        vm.load(null)
        await { vm.state.first { it.error != null && !it.restoringPhotos } }
        vm.addPhotos(listOf(source(2)))
        vm.removePhoto(staged.fileName)
        assertEquals(listOf(staged), vm.state.value.photos)

        await { db.useWriterConnection { it.execSQL("ALTER TABLE entries_gone RENAME TO entries") } }
        vm.save()
        val done = await { vm.state.first { it.photos.size == 2 && !it.addingPhotos } }
        assertFalse(done.settling)
        assertEquals(staged, done.photos.first())
    }

    @Test fun photosCannotChangeOnceSaved() {
        val vm = editor()
        vm.load(null)
        await { vm.state.first { it.loaded } }
        vm.addPhotos(listOf(source(1)))
        val photo = await { vm.state.first { it.photos.size == 1 && !it.addingPhotos } }.photos.single()
        vm.save()
        await { vm.state.first { it.saved } }
        vm.addPhotos(listOf(source(2)))
        vm.removePhoto(photo.fileName)
        val after = vm.state.value
        assertEquals(listOf(photo), after.photos)
        assertEquals("Photos can't be changed while saving.", after.error.english())
        assertFalse(after.photosEditable)
    }

    @Test fun editingOnlyTheTextKeepsThePhotos() {
        val seed = editor()
        seed.load(null)
        await { seed.state.first { it.loaded } }
        seed.setText("before")
        seed.addPhotos(listOf(source(1), source(2)))
        val photos = await { seed.state.first { it.photos.size == 2 && !it.addingPhotos } }.photos
        seed.save()
        val id = await { seed.state.first { it.savedId != null } }.savedId!!

        val edit = editor()
        edit.load(id)
        await { edit.state.first { it.loaded && it.photos.size == 2 } }
        edit.setText("after")
        edit.save()
        await { edit.state.first { it.saved } }
        val stored = await { journal.item(id).first { it?.text == "after" } }!!
        assertEquals(photos, stored.photos)
        assertTrue(store.deleted.isEmpty())
    }

    /** A store whose reads all fail, like a Keystore that is briefly unavailable. */
    private class FailingReads(private val inner: PhotoStore) : PhotoStore by inner {
        override suspend fun read(fileName: String, variant: PhotoVariant): ByteArray? = null
    }

    @Test fun aRestoreNeverDropsPhotosTheEntryAlreadyHolds() {
        val seed = editor()
        seed.load(null)
        await { seed.state.first { it.loaded } }
        seed.addPhotos(listOf(source(1), source(2)))
        val photos = await { seed.state.first { it.photos.size == 2 && !it.addingPhotos } }.photos
        seed.save()
        val id = await { seed.state.first { it.savedId != null } }.savedId!!

        // Recreated with the entry's photos staged, while no file can be read back.
        val handle = SavedStateHandle(mapOf(STAGED_PHOTOS_KEY to photos.toSaved()))
        val edit = editor(handle, FailingReads(store))
        edit.load(id)
        val restored = await { edit.state.first { it.loaded } }
        assertEquals(photos, restored.photos)
        edit.setText("after")
        edit.save()
        await { edit.state.first { it.saved } }
        assertEquals(photos, await { journal.item(id).first { it?.text == "after" } }!!.photos)
        assertTrue(store.deleted.isEmpty())
    }

    @Test fun aPickBeforeANewEntryLoadsIsAdded() {
        val vm = editor()
        vm.addPhotos(listOf(source(1)))
        vm.load(null)
        await { vm.state.first { it.photos.size == 1 && !it.addingPhotos } }
    }

    @Test fun anEditorAddingPhotosAsksBeforeLeaving() {
        val vm = editor()
        vm.load(null)
        await { vm.state.first { it.loaded } }
        assertFalse(vm.state.value.isDirty)
        val slow = CompletableDeferred<Unit>()
        vm.addPhotos(
            listOf({
                slow.await()
                byteArrayOf(1)
            }),
        )
        assertTrue(vm.state.value.isDirty)
        slow.complete(Unit)
        await { vm.state.first { it.photos.size == 1 && !it.addingPhotos } }
        assertTrue(vm.state.value.isDirty)
    }
}
