package com.lattice.features.journal.entry

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.features.journal.TestViewModels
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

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

    private fun editor(handle: SavedStateHandle = SavedStateHandle()): EntryEditorViewModel {
        val vm = vms.track(EntryEditorViewModel(journal, people, clock, store, handle))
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
        assertEquals("This photo can't be added.", s.error)
        assertTrue(s.photos.isEmpty())
        assertFalse(s.addingPhotos)
    }

    @Test fun anUnreadablePhotoShowsTheMessageAndOthersStay() {
        val vm = editor()
        vm.load(null)
        await { vm.state.first { it.loaded } }
        vm.addPhotos(listOf(source(1), { error("gone") }, source(3)))
        val s = await { vm.state.first { it.error != null && !it.addingPhotos } }
        assertEquals("This photo can't be added.", s.error)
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
}
