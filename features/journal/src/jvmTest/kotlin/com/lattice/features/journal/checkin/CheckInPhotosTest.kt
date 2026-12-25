package com.lattice.features.journal.checkin

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.mood.Face
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.FixedAppClock
import com.lattice.features.journal.TestViewModels
import com.lattice.features.journal.english
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.photos.STAGED_PHOTOS_KEY
import com.lattice.features.journal.photos.toSaved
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
class CheckInPhotosTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var trackers: TrackerRepository
    private lateinit var store: InMemoryPhotoStore
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
        db = inMemoryLatticeDatabase()
        store = InMemoryPhotoStore()
        journal = JournalRepository(db, clock, store)
        people = PeopleRepository(db, journal, clock)
        trackers = TrackerRepository(db)
    }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun checkIn(handle: SavedStateHandle = SavedStateHandle()): CheckInViewModel {
        val vm = vms.track(
            CheckInViewModel(
                journal,
                trackers,
                people,
                store,
                handle,
                FixedAppClock(Instant.parse("2026-12-04T12:00:00Z")),
                SaveMoments(journal, InMemoryReminderSettings(), FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))),
            ),
        )
        vm.state.onEach { }.launchIn(scope)
        return vm
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun source(vararg b: Byte): suspend () -> ByteArray = { b }

    @Test fun checkInSavesPhotosWithoutANote() {
        val vm = checkIn()
        vm.selectFace(Face.GOOD)
        vm.addPhotos(listOf(source(1), source(2)))
        val s = await { vm.state.first { it.photos.size == 2 && !it.addingPhotos && it.canSave } }
        vm.save()
        await { vm.state.first { it.saved } }
        val stored = await { journal.timeline().first().single() }
        assertEquals("", stored.text)
        assertEquals(s.photos.map { it.fileName }, stored.photos.map { it.fileName })
    }

    @Test fun aRefusedPhotoShowsTheMessage() {
        val vm = checkIn()
        store.fail = true
        vm.addPhotos(listOf(source(1)))
        val s = await { vm.state.first { it.error != null } }
        assertEquals("This photo can't be added.", s.error.english())
        assertTrue(s.photos.isEmpty())
        assertFalse(s.addingPhotos)
    }

    @Test fun photosSurviveRecreationAndRemoveWorks() {
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        first.addPhotos(listOf(source(1), source(2)))
        val before = await { first.state.first { it.photos.size == 2 && !it.addingPhotos } }
        first.removePhoto(before.photos[0].fileName)
        await { first.state.first { it.photos.size == 1 } }

        val second = checkIn(handle)
        val after = await { second.state.first { it.photos.size == 1 } }
        assertEquals(before.photos[1], after.photos.single())
    }

    @Test fun aRestoreSavesTheMergedListAgain() {
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        first.addPhotos(listOf(source(1)))
        val kept = await { first.state.first { it.photos.size == 1 && !it.addingPhotos } }.photos.single()
        // A second staged name whose file is gone (swept) is dropped by the restore.
        handle[STAGED_PHOTOS_KEY] = ArrayList(handle.get<List<String>>(STAGED_PHOTOS_KEY)!! + "1|1|gone")

        val second = checkIn(handle)
        await { second.state.first { it.photos == listOf(kept) } }
        val saved = await { snapshotFlow(handle).first { it.size == 1 } }
        assertEquals(listOf(kept).toSaved(), saved)
    }

    private fun snapshotFlow(handle: SavedStateHandle) = handle.getStateFlow<List<String>>(STAGED_PHOTOS_KEY, emptyList())

    /** [store], except that file checks wait for [gate]. */
    private class GatedExists(private val inner: PhotoStore, val gate: CompletableDeferred<Unit>) : PhotoStore by inner {
        override suspend fun exists(fileName: String): Boolean {
            gate.await()
            return inner.exists(fileName)
        }
    }

    @Test fun aCheckInWaitsForItsRestoredPhotosBeforeSaving() {
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        first.addPhotos(listOf(source(1)))
        val restored = await { first.state.first { it.photos.size == 1 && !it.addingPhotos } }.photos.single()

        val gated = GatedExists(store, CompletableDeferred())
        val second = vms.track(
            CheckInViewModel(
                journal,
                trackers,
                people,
                gated,
                handle,
                FixedAppClock(Instant.parse("2026-12-04T12:00:00Z")),
                SaveMoments(journal, InMemoryReminderSettings(), FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))),
            ),
        )
        second.state.onEach { }.launchIn(scope)
        second.selectFace(Face.GOOD)
        second.addPhotos(listOf(source(2)))
        val waiting = await { second.state.first { it.face == Face.GOOD } }
        assertFalse(waiting.canSave)
        assertTrue(waiting.photos.isEmpty())
        second.save()

        gated.gate.complete(Unit)
        val done = await { second.state.first { it.photos.size == 2 && it.canSave } }
        assertEquals(restored, done.photos.first())
        second.save()
        await { second.state.first { it.saved } }
        assertEquals(done.photos, await { journal.timeline().first().single() }.photos)
    }

    @Test fun photosCannotChangeOnceSaved() {
        val vm = checkIn()
        vm.selectFace(Face.GOOD)
        vm.addPhotos(listOf(source(1)))
        val photo = await { vm.state.first { it.photos.size == 1 && it.canSave } }.photos.single()
        vm.save()
        await { vm.state.first { it.saved } }
        vm.addPhotos(listOf(source(2)))
        vm.removePhoto(photo.fileName)
        val after = await { vm.state.first { it.error != null } }
        assertEquals(listOf(photo), after.photos)
        assertEquals("Photos can't be changed while saving.", after.error.english())
        assertFalse(after.photosEditable)
    }
}
