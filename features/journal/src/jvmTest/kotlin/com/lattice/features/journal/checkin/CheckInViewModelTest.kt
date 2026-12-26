package com.lattice.features.journal.checkin

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.useReaderConnection
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.MomentLine
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.journal.TestViewModels
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.saving.SaveMarker
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class CheckInViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var trackers: TrackerRepository
    private lateinit var vm: CheckInViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))

    /** Every ViewModel a test builds; stopped and awaited before the database closes and Main is reset. */
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        people = PeopleRepository(db, journal, clock)
        trackers = TrackerRepository(db)
        vm =
            CheckInViewModel(
                journal,
                trackers,
                people,
                InMemoryPhotoStore(),
                SavedStateHandle(),
                clock,
                SaveMoments(journal, InMemoryReminderSettings(), clock),
            ).also {
                vms.track(it)
            }
        // Keep the WhileSubscribed state flow hot.
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    // The form is mirrored into the saved state by its own coroutine, which can still be running on a
    // database thread when a state the test waited for arrives: wait for the mirror, never read it once.
    private fun awaitSaved(handle: SavedStateHandle, key: String, ready: (String?) -> Boolean): String? =
        await {
            while (!ready(handle.get<String>(key))) delay(5)
            handle.get<String>(key)
        }

    private fun loaded(): CheckInUiState = await { vm.state.first { it.board.isNotEmpty() } }

    private fun trackerId(tag: String): Long = await { trackers.all().first().single { it.tag == tag }.id }

    /** The state flow is combined off-thread, so wait for it to reflect the last action. */
    private fun until(pred: (CheckInUiState) -> Boolean): CheckInUiState = await { vm.state.first(pred) }

    private fun savedState(): CheckInUiState = await { vm.state.first { it.saved || it.error != null } }

    private fun onlyItem() = await { journal.timeline().first().single() }

    @Test fun cannotSaveWithoutFace() {
        assertFalse(vm.state.value.canSave)
        vm.selectFace(Face.GOOD)
        assertTrue(until { it.canSave }.canSave)
    }

    @Test fun showsThreePeopleInRepositoryOrderAndKeepsSelectedPeopleBeyondThem() {
        val ids = listOf("Ari", "Bea", "Cora", "Dana").map { name ->
            (await { people.create(name, name.lowercase()) } as DataResult.Success).data
        }
        val initial = until { it.people.size == 3 }
        assertEquals(listOf("Ari", "Bea", "Cora"), initial.people.map { it.name })

        vm.toggleWith(ids.last())
        val selected = until { it.people.any { person -> person.id == ids.last() && person.selected } }
        assertEquals(listOf("Ari", "Bea", "Cora", "Dana"), selected.people.map { it.name })
    }

    @Test fun saveWritesMoodOnly() {
        vm.selectFace(Face.GOOD)
        vm.save()
        assertTrue(savedState().saved)
        val item = onlyItem()
        assertEquals(Mood(0.5, null), item.mood)
        assertTrue(item.trackers.isEmpty())
        assertTrue(item.withPeople.isEmpty())
    }

    @Test fun countTrackerAccumulates() {
        loaded()
        val coffee = trackerId("coffee")
        repeat(3) { vm.tapTracker(coffee) }
        assertEquals(3, until { st -> st.board.single { it.id == coffee }.count == 3 }.board.single { it.id == coffee }.count)
        vm.selectFace(Face.MEH)
        vm.save()
        savedState()
        val event = onlyItem().trackers.single()
        assertEquals(3.0, event.value)
        assertEquals("coffee", event.tag)
    }

    @Test fun countResetClearsTap() {
        loaded()
        val coffee = trackerId("coffee")
        vm.tapTracker(coffee)
        vm.resetTracker(coffee)
        vm.selectFace(Face.MEH)
        vm.save()
        savedState()
        assertTrue(onlyItem().trackers.isEmpty())
    }

    @Test fun toggleTrackerFlipsOnAndOff() {
        loaded()
        val toggle = await { trackers.board().first().first { it.kind == com.lattice.core.data.db.TrackerKind.TOGGLE }.id }
        vm.tapTracker(toggle)
        until { st -> st.board.single { it.id == toggle }.active }
        vm.tapTracker(toggle)
        until { st -> !st.board.single { it.id == toggle }.active }
    }

    @Test fun valueTrackerStoresValueAndClearingRemovesIt() {
        loaded()
        val valued = await { trackers.board().first().first { it.kind == com.lattice.core.data.db.TrackerKind.VALUE }.id }
        vm.setTrackerValue(valued, 7.5)
        vm.setTrackerValue(valued, null)
        vm.setTrackerValue(valued, 6.5)
        vm.selectFace(Face.GREAT)
        vm.save()
        savedState()
        assertEquals(6.5, onlyItem().trackers.single().value)
    }

    @Test fun someoneDeletedAfterBeingMarkedIsLeftOutAndTheCheckInStillSaves() {
        val sam = await { ok(people.create("Sam", "sam")) }
        val ada = await { ok(people.create("Ada", "ada")) }
        await { vm.state.first { st -> st.people.any { it.id == sam } } }
        vm.toggleWith(sam)
        vm.toggleWith(ada)
        // People opens above the check-in; Sam is deleted there.
        await { ok(people.delete(sam)) }
        until { st -> st.people.none { it.id == sam } }
        vm.selectFace(Face.GOOD)
        vm.save()
        assertTrue(savedState().saved)
        assertEquals(listOf(ada), onlyItem().withPeople.map { it.id })
    }

    @Test fun withModeStored() {
        val sam = await { ok(people.create("Sam", "sam")) }
        vm.state.value // ensure subscribed
        await { vm.state.first { st -> st.people.any { it.id == sam } } }
        vm.toggleWith(sam)
        vm.setMode(sam, ContactMode.IN_PERSON)
        vm.selectFace(Face.GOOD)
        vm.save()
        savedState()
        val with = onlyItem().withPeople.single()
        assertEquals(sam, with.id)
        val mode = await {
            db.useReaderConnection { c ->
                c.usePrepared("SELECT mode FROM entry_contacts") { st ->
                    st.step()
                    st.getText(0)
                }
            }
        }
        assertEquals("in_person", mode)
    }

    @Test fun togglingWithTwiceDeselectsAndNullModeAllowed() {
        val sam = await { ok(people.create("Sam", "sam")) }
        await { vm.state.first { st -> st.people.any { it.id == sam } } }
        vm.toggleWith(sam)
        vm.setMode(sam, ContactMode.CALL)
        vm.toggleWith(sam)
        until { st -> !st.people.single { it.id == sam }.selected }
        vm.toggleWith(sam)
        assertNull(until { st -> st.people.single { it.id == sam }.selected }.people.single { it.id == sam }.mode)
    }

    @Test fun archivedPeopleAreHiddenAndRowCapsAtThree() {
        val ids = await { (1..10).map { ok(people.create("P$it", "p$it")) } }
        await { ok(people.setArchived(ids[0], true)) }
        // Wait for these three, not for any three: the state may still be catching up with the ten
        // creates, and the first three of them include the one archived since.
        val st = await { vm.state.first { s -> s.people.map { it.name } == listOf("P10", "P2", "P3") } }
        assertEquals(3, st.people.size)
        assertTrue(st.people.none { it.id == ids[0] })
    }

    @Test fun energyStepMapsToFixedPoint() {
        vm.selectFace(Face.GOOD)
        vm.selectEnergy(EnergyStep.LOW)
        vm.save()
        savedState()
        assertEquals(Mood(0.5, -1.0), onlyItem().mood)
    }

    @Test fun noteIsSaved() {
        vm.selectFace(Face.GOOD)
        vm.setNote("long day")
        vm.save()
        savedState()
        assertEquals("long day", onlyItem().text)
    }

    @Test fun saveWithoutFaceDoesNothing() {
        vm.save()
        assertFalse(vm.state.value.saved)
        assertFalse(vm.state.value.canSave)
        assertTrue(await { journal.timeline().first() }.isEmpty())
    }

    @Test fun saveErrorShowsMessageAndAllowsRetry() {
        vm.selectFace(Face.GOOD)
        vm.setTrackerValue(9_999L, 1.0) // no such tracker: the event's foreign key fails
        vm.save()
        val failed = savedState()
        assertFalse(failed.saved)
        assertTrue(failed.error != null)
        assertTrue(await { journal.timeline().first() }.isEmpty())
        // Retry after removing the bad tap.
        vm.resetTracker(9_999L)
        until { it.canSave && it.error != null }
        vm.save()
        assertTrue(until { it.saved }.saved)
        assertNull(vm.state.value.error)
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    @Test fun doubleSaveWritesOnce() {
        vm.selectFace(Face.GOOD)
        vm.save()
        vm.save()
        savedState()
        vm.save()
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    private fun <T> ok(r: DataResult<T>): T = (r as DataResult.Success).data

    private fun checkIn(handle: SavedStateHandle) =
        CheckInViewModel(journal, trackers, people, InMemoryPhotoStore(), handle, clock, SaveMoments(journal, InMemoryReminderSettings(), clock)).also {
            vms.track(it)
            it.state.onEach { }.launchIn(scope)
        }

    @Test fun checkInFormComesBackAfterRecreation() {
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        await { first.state.first { it.board.isNotEmpty() } }
        val coffee = trackerId("coffee")
        val walk = trackerId("walk")
        val sam = await { ok(people.create("Sam", "sam")) }
        first.selectFace(Face.GOOD)
        first.selectEnergy(EnergyStep.HIGH)
        first.tapTracker(walk)
        first.tapTracker(coffee)
        first.tapTracker(coffee)
        first.toggleWith(sam)
        first.setMode(sam, ContactMode.CALL)
        first.setNote("n")
        awaitSaved(handle, "checkin_draft") { it?.contains("\"n\"") == true }

        val second = checkIn(handle)
        val s = await {
            second.state.first { st -> st.board.isNotEmpty() && st.people.any { it.id == sam } }
        }
        assertEquals(Face.GOOD, s.face)
        assertEquals(EnergyStep.HIGH, s.energy)
        assertTrue(s.board.single { it.id == walk }.active)
        assertEquals(2, s.board.single { it.id == coffee }.count)
        val chip = s.people.single { it.id == sam }
        assertTrue(chip.selected)
        assertEquals(ContactMode.CALL, chip.mode)
        assertEquals("n", s.note)
    }

    @Test fun emptyCheckInSavesNoDraft() {
        val handle = SavedStateHandle()
        val c = checkIn(handle)
        await { c.state.first { it.board.isNotEmpty() } }
        assertEquals(null, handle.get<String>("checkin_draft"))
    }

    @Test fun savedCheckInClearsTheDraft() {
        val handle = SavedStateHandle()
        val c = checkIn(handle)
        c.selectFace(Face.GOOD)
        assertNotNull(handle.get<String>("checkin_draft"))
        c.save()
        await { c.state.first { it.saved } }
        assertEquals(null, awaitSaved(handle, "checkin_draft") { it == null })
    }

    @Test fun overCapNoteIsNotSaved() {
        val handle = SavedStateHandle()
        val c = checkIn(handle)
        c.setNote("x".repeat(100_001))
        assertEquals(null, handle.get<String>("checkin_draft"))
    }

    @Test fun escapedNoteOverTheCapIsNotSaved() {
        val handle = SavedStateHandle()
        val c = checkIn(handle)
        c.setNote("\n".repeat(60_000))
        assertEquals(null, handle.get<String>("checkin_draft"))
    }

    @Test fun goingOverTheCapKeepsTheLastCheckInThatFit() {
        val handle = SavedStateHandle()
        val c = checkIn(handle)
        c.setNote("fits")
        c.setNote("x".repeat(100_001))
        awaitSaved(handle, "checkin_draft") { it?.contains("fits") == true }
        val second = checkIn(handle)
        assertEquals("fits", await { second.state.first { it.board.isNotEmpty() } }.note)
    }

    @Test fun nonFiniteValueIsNotKept() {
        loaded()
        val valued = await { trackers.board().first().first { it.kind == com.lattice.core.data.db.TrackerKind.VALUE }.id }
        fun valueIs(v: Double?) = until { s -> s.board.first { it.id == valued }.value == v }
        // Each step is seen before the next, so a null at the end cannot be one left from before.
        vm.setTrackerValue(valued, 7.5)
        valueIs(7.5)
        vm.setTrackerValue(valued, Double.POSITIVE_INFINITY)
        valueIs(null)
        vm.setTrackerValue(valued, 7.5)
        valueIs(7.5)
        vm.setTrackerValue(valued, Double.NaN)
        valueIs(null)
    }

    @Test fun earlierTodayListsWhatEarlierCheckInsLogged() {
        loaded()
        val coffee = trackerId("coffee")
        val walk = trackerId("walk")
        await { ok(journal.saveCheckIn(CheckInDraft(Mood(0.5, null), listOf(TrackerTap(coffee, 2.0), TrackerTap(walk, null)), emptyList(), ""))) }
        val s = until { it.earlierToday.size == 2 }
        assertEquals(mapOf(coffee to 2.0, walk to null), s.earlierToday.associate { it.id to it.amount })
        // A count's day so far adds this check-in's taps; the chip counts only this check-in's.
        vm.tapTracker(coffee)
        val tapped = until { it.board.first { t -> t.id == coffee }.count == 1 }
        assertEquals(3.0, tapped.earlierToday.first { it.id == coffee }.amount)
        vm.selectFace(Face.GOOD)
        vm.save()
        until { it.saved }
        // Saved on its own: the earlier check-in keeps its 2, this one has 1.
        val counts =
            await {
                db.useReaderConnection { c ->
                    c.usePrepared("SELECT value FROM tracker_events WHERE tracker_id = $coffee ORDER BY id") { st ->
                        buildList { while (st.step()) add(st.getDouble(0)) }
                    }
                }
            }
        assertEquals(listOf(2.0, 1.0), counts)
    }

    /** CodeRabbit on #181: before the first emission the chips are live, so the state starts in the clock's zone. */
    @Test fun theStateStartsInTheClocksZone() {
        val berlin = TimeZone.of("Europe/Berlin")
        val zoned = object : AppClock {
            override fun now() = Instant.parse("2026-12-03T10:00:00Z")
            override fun timeZone() = berlin
        }
        val c = CheckInViewModel(
            journal,
            trackers,
            people,
            InMemoryPhotoStore(),
            SavedStateHandle(),
            zoned,
            SaveMoments(journal, InMemoryReminderSettings(), zoned),
        )
            .also { vms.track(it) }
        // Nothing collects it yet: this is the initial value the screen's first frame shows.
        assertEquals(berlin, c.state.value.zone)
    }

    @Test fun todaySoFarTurnsOverAtMidnightWhileOpen() {
        val late = object : AppClock {
            var at = Instant.parse("2026-12-03T23:59:59.800Z")
            override fun now() = at
            override fun timeZone() = TimeZone.UTC
        }
        val coffee = trackerId("coffee")
        await { ok(journal.saveCheckIn(CheckInDraft(Mood(0.5, null), listOf(TrackerTap(coffee, 2.0)), emptyList(), ""))) }
        val c = CheckInViewModel(
            journal,
            trackers,
            people,
            InMemoryPhotoStore(),
            SavedStateHandle(),
            late,
            SaveMoments(journal, InMemoryReminderSettings(), late),
        ).also {
            vms.track(it)
            it.state.onEach { }.launchIn(scope)
        }
        assertTrue(await { c.state.first { it.board.isNotEmpty() } }.earlierToday.isEmpty())
        // Midnight passes with the screen open and untouched: no tap, no resume.
        late.at = clock.now()
        assertEquals(2.0, await { c.state.first { it.earlierToday.isNotEmpty() } }.earlierToday.single().amount)
    }

    @Test fun todaySoFarFollowsTheDayAfterMidnight() {
        val late = object : AppClock {
            var at = Instant.parse("2026-12-03T23:59:00Z")
            override fun now() = at
            override fun timeZone() = TimeZone.UTC
        }
        val c = CheckInViewModel(
            journal,
            trackers,
            people,
            InMemoryPhotoStore(),
            SavedStateHandle(),
            late,
            SaveMoments(journal, InMemoryReminderSettings(), late),
        ).also {
            vms.track(it)
            it.state.onEach { }.launchIn(scope)
        }
        val coffee = trackerId("coffee")
        // Saved on the 4th (the repository's clock).
        await { ok(journal.saveCheckIn(CheckInDraft(Mood(0.5, null), listOf(TrackerTap(coffee, 2.0)), emptyList(), ""))) }
        assertTrue(await { c.state.first { it.board.isNotEmpty() } }.earlierToday.isEmpty())
        late.at = clock.now()
        c.refreshDay()
        assertEquals(2.0, await { c.state.first { it.earlierToday.isNotEmpty() } }.earlierToday.single().amount)
    }

    @Test fun aRestoredCheckInWhoseSaveWentThroughCloses() {
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        await { first.state.first { it.board.isNotEmpty() } }
        first.selectFace(Face.GOOD)
        first.setNote("before home")
        val kept = awaitSaved(handle, "checkin_draft") { it?.contains("before home") == true }!!
        first.save()
        await { first.state.first { it.saved } }
        // What Android kept at onStop, while the save was still running: the form and the save marker.
        val stale = SavedStateHandle(mapOf("checkin_draft" to kept, "checkin_saving" to handle.get<String>("checkin_saving")!!))
        val second = checkIn(stale)
        val restored = await { second.state.first { it.saved } }
        // It closes as saved, with no second save moment (#125).
        assertNull(restored.moment)
        assertNull(awaitSaved(stale, "checkin_draft") { it == null })
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    @Test fun aRestoredMarkerWithoutAFormStillFindsTheSave() {
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        await { first.state.first { it.board.isNotEmpty() } }
        first.selectFace(Face.GOOD)
        first.setNote("saved then killed")
        first.save()
        await { first.state.first { it.saved } }
        val stale = SavedStateHandle(mapOf("checkin_saving" to handle.get<String>("checkin_saving")!!))
        val second = checkIn(stale)
        assertTrue(await { second.state.first { it.saved } }.saved)
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    @Test fun aRestoredOverCapCheckInWhoseSaveWentThroughCloses() {
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        await { first.state.first { it.board.isNotEmpty() } }
        first.selectFace(Face.GOOD)
        first.setNote("fits")
        // Too long to keep: the draft keeps "fits", the marker what was saved.
        first.setNote("x".repeat(100_001))
        val kept = awaitSaved(handle, "checkin_draft") { it?.contains("fits") == true }!!
        first.save()
        await { first.state.first { it.saved } }
        val stale = SavedStateHandle(mapOf("checkin_draft" to kept, "checkin_saving" to handle.get<String>("checkin_saving")!!))
        val second = checkIn(stale)
        assertTrue(await { second.state.first { it.saved } }.saved)
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    @Test fun aRestoredCheckInWhoseSaveNeverLandedStays() {
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        await { first.state.first { it.board.isNotEmpty() } }
        first.selectFace(Face.GOOD)
        first.setNote("before home")
        val kept = awaitSaved(handle, "checkin_draft") { it?.contains("before home") == true }!!
        val marker = SaveMarker(clock.now().toEpochMilliseconds(), "before home".hashCode(), Face.GOOD.valence, null)
        val stale = SavedStateHandle(mapOf("checkin_draft" to kept, "checkin_saving" to marker.encode()))
        val second = checkIn(stale)
        val s = await { second.state.first { it.board.isNotEmpty() && it.canSave } }
        assertEquals("before home", s.note)
        assertFalse(s.saved)
        // No race: the check removes the marker before the update that ends it (canSave is off until then).
        assertNull(stale.get<String>("checkin_saving"))
        // Unlocked: the form can be edited again.
        second.setNote("edited")
        assertEquals("edited", await { second.state.first { it.note == "edited" } }.note)
    }

    /** A saved check-in brings its save moment (#125): its face, its time, its line and the offer. */
    @Test fun aNewCheckInShowsTheMoment() {
        loaded()
        vm.selectFace(Face.GOOD)
        until { it.canSave }
        vm.save()
        val s = until { it.saved }
        val m = assertNotNull(s.moment)
        assertEquals(Face.GOOD, m.face)
        assertEquals(LocalDateTime(2026, 12, 4, 12, 0), m.at)
        assertEquals(MomentLine.ThisWeek(EntryKind.CHECKIN, 1), m.line)
        assertTrue(m.offer)
    }

    @Test fun aSeededPersonIsMarkedOnAFreshForm() {
        val id = await { ok(people.create("Dana Lee", "dana")) }
        val c = checkIn(SavedStateHandle())
        c.seedWith(id)
        val st = await { c.state.first { s -> s.people.any { it.id == id && it.selected } } }
        assertEquals(null, st.people.single { it.id == id }.mode)
        assertEquals(id, st.seededWith)
    }

    @Test fun aRestoredDraftWinsOverTheSeed() {
        val a = await { ok(people.create("Ana", "ana")) }
        val b = await { ok(people.create("Bo", "bo")) }
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        await { first.state.first { it.people.size == 2 } }
        first.setNote("kept")
        first.toggleWith(a)
        awaitSaved(handle, "checkin_draft") { it?.contains("kept") == true }

        val second = checkIn(handle)
        second.seedWith(b)
        val st = await { second.state.first { s -> s.people.size == 2 && s.people.any { it.id == a && it.selected } } }
        assertEquals("kept", st.note)
        assertTrue(st.people.none { it.id == b && it.selected })
        // The seed wasn't applied, so no mark is exempt from the discard prompt, now or after another restore.
        assertEquals(null, st.seededWith)
        assertEquals(null, await { checkIn(handle).state.first { it.people.size == 2 } }.seededWith)
    }

    @Test fun theSeedIsTakenOnce() {
        val a = await { ok(people.create("Ana", "ana")) }
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        first.seedWith(a)
        await { first.state.first { s -> s.people.any { it.id == a && it.selected } } }
        first.toggleWith(a)
        await { first.state.first { s -> s.people.none { it.selected } } }
        awaitSaved(handle, "checkin_draft") { it == null }

        // The process was killed: the restored check-in asks for the seed again, and does not get it.
        val second = checkIn(handle)
        second.seedWith(a)
        val st = await { second.state.first { it.people.isNotEmpty() } }
        assertTrue(st.people.none { it.selected })
    }

    @Test fun aSeededPersonArchivedBeforeSaveIsLeftOut() {
        val a = await { ok(people.create("Ana", "ana")) }
        val c = checkIn(SavedStateHandle())
        c.seedWith(a)
        c.selectFace(Face.GOOD)
        await { c.state.first { s -> s.people.any { it.id == a && it.selected } } }
        await { ok(people.setArchived(a, true)) }
        await { c.state.first { it.people.isEmpty() } }
        c.save()
        assertTrue(await { c.state.first { it.saved || it.error != null } }.saved)
        assertTrue(onlyItem().withPeople.isEmpty())
    }

    /** Ari, Bea, Cora (the recent three) and Dana (beyond them), in repository order. */
    private fun fourPeople(): List<Long> {
        val ids = listOf("Ari", "Bea", "Cora", "Dana").map { name -> await { ok(people.create(name, name.lowercase())) } }
        until { it.people.size == 3 }
        return ids
    }

    @Test fun aPickedPersonStaysOnTheChipsWhenUnmarked() {
        val dana = fourPeople().last()
        await { vm.setPeople(listOf(dana)) }
        until { s -> s.people.any { it.id == dana && it.selected } }
        vm.toggleWith(dana)
        val st = until { s -> s.people.any { it.id == dana && !it.selected } }
        assertEquals(listOf("Ari", "Bea", "Cora", "Dana"), st.people.map { it.name })
    }

    @Test fun pickingSomeoneMarkedKeepsTheirMode() {
        val dana = fourPeople().last()
        vm.toggleWith(dana)
        vm.setMode(dana, ContactMode.IN_PERSON)
        until { s -> s.people.any { it.id == dana && it.mode == ContactMode.IN_PERSON } }
        await { vm.setPeople(listOf(dana)) }
        val chip = until { s -> s.people.any { it.id == dana } }.people.single { it.id == dana }
        assertTrue(chip.selected)
        assertEquals(ContactMode.IN_PERSON, chip.mode)
    }

    /** The picker hands back everyone ticked (#199): the rest are unmarked, and those kept keep their mode. */
    @Test fun thePickersChoiceReplacesWhoIsMarked() {
        val (ari, bea, _, dana) = fourPeople()
        vm.toggleWith(ari)
        vm.toggleWith(bea)
        vm.setMode(bea, ContactMode.CALL)
        until { s -> s.people.any { it.id == bea && it.mode == ContactMode.CALL } }
        await { vm.setPeople(listOf(bea, dana)) }
        val st = until { s -> s.people.any { it.id == dana && it.selected } }
        assertEquals(mapOf(bea to ContactMode.CALL, dana to null), st.people.filter { it.selected }.associate { it.id to it.mode })
        await { vm.setPeople(emptyList()) }
        until { s -> s.people.none { it.selected } }
    }

    @Test fun aPickedRecentPersonShowsOnce() {
        val ari = fourPeople().first()
        await { vm.setPeople(listOf(ari)) }
        vm.toggleWith(ari)
        val st = until { s -> s.people.any { it.id == ari && !it.selected } }
        assertEquals(listOf("Ari", "Bea", "Cora"), st.people.map { it.name })
    }

    @Test fun thePickedPeopleComeBackWithARestoredDraft() {
        val dana = await { listOf("Ari", "Bea", "Cora", "Dana").map { ok(people.create(it, it.lowercase())) } }.last()
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        await { first.state.first { it.people.size == 3 } }
        first.selectFace(Face.GOOD)
        await { first.setPeople(listOf(dana)) }
        first.toggleWith(dana)
        // Picked, and no longer marked: an empty "with" list is left out of the JSON.
        awaitSaved(handle, "checkin_draft") { it?.contains("picked") == true && !it.contains("\"with\"") }

        val second = checkIn(handle)
        val st = await { second.state.first { s -> s.people.any { it.id == dana } } }
        val chip = st.people.single { it.id == dana }
        assertFalse(chip.selected)
    }

    @Test fun aDraftWithoutPickedRestores() {
        val dana = await { listOf("Ari", "Bea", "Cora", "Dana").map { ok(people.create(it, it.lowercase())) } }.last()
        // A draft as written before #160.
        val handle = SavedStateHandle(mapOf("checkin_draft" to """{"face":"GOOD","with":[{"personId":$dana,"mode":null}],"note":"kept"}"""))
        val c = checkIn(handle)
        val st = await { c.state.first { s -> s.people.any { it.id == dana } } }
        assertEquals(Face.GOOD, st.face)
        assertEquals("kept", st.note)
        assertTrue(st.people.single { it.id == dana }.selected)
    }

    @Test fun anUnmarkedSeedStaysOnTheChips() {
        val dana = await { listOf("Ari", "Bea", "Cora", "Dana").map { ok(people.create(it, it.lowercase())) } }.last()
        val c = checkIn(SavedStateHandle())
        c.seedWith(dana)
        await { c.state.first { s -> s.people.any { it.id == dana && it.selected } } }
        c.toggleWith(dana)
        val st = await { c.state.first { s -> s.people.any { it.id == dana && !it.selected } } }
        assertEquals(listOf("Ari", "Bea", "Cora", "Dana"), st.people.map { it.name })
    }

    @Test fun aPickedPersonArchivedLaterLeavesTheChips() {
        val dana = fourPeople().last()
        vm.selectFace(Face.GOOD)
        await { vm.setPeople(listOf(dana)) }
        vm.toggleWith(dana)
        until { s -> s.people.any { it.id == dana && !it.selected } }
        await { ok(people.setArchived(dana, true)) }
        val st = until { s -> s.people.none { it.id == dana } }
        assertEquals(listOf("Ari", "Bea", "Cora"), st.people.map { it.name })
    }

    /** A new check-in moved to yesterday evening lands there (#162); a restored marker carries its time and finds it. */
    @Test fun aNewCheckInMovedToYesterdayLandsThere() {
        val handle = SavedStateHandle()
        val first = checkIn(handle)
        await { first.state.first { it.board.isNotEmpty() } }
        val at = Instant.parse("2026-12-03T19:30:00Z")
        first.selectFace(Face.GOOD)
        first.setNote("late")
        first.setOccurredAt(at)
        assertTrue(await { first.state.first { it.occurredAt == at } }.hasExtras(), "a moved time asks before discarding")
        first.save()
        val saved = await { first.state.first { it.saved } }
        assertEquals(LocalDateTime(2026, 12, 3, 19, 30), saved.moment?.at)
        val item = onlyItem()
        assertEquals(at, item.occurredAt)
        assertEquals(kotlinx.datetime.LocalDate(2026, 12, 3), item.localDate)
        assertEquals(at.toEpochMilliseconds(), SaveMarker.decode(handle.get<String>("checkin_saving"))?.occurredAtMs)

        val second = checkIn(SavedStateHandle(mapOf("checkin_saving" to handle.get<String>("checkin_saving")!!)))
        assertTrue(await { second.state.first { it.saved } }.saved)
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    @Test fun aNewCheckInLeftOnTheClockSavesAtSaveTime() {
        vm.selectFace(Face.GOOD)
        assertNull(until { it.canSave }.occurredAt)
        vm.save()
        until { it.saved }
        assertEquals(clock.now(), onlyItem().occurredAt)
    }

    @Test fun todaySoFarIsHiddenForAnotherDay() {
        loaded()
        val coffee = trackerId("coffee")
        await { ok(journal.saveCheckIn(CheckInDraft(Mood(0.5, null), listOf(TrackerTap(coffee, 2.0)), emptyList(), ""))) }
        until { it.earlierToday.isNotEmpty() }
        vm.setOccurredAt(clock.now() - kotlin.time.Duration.parse("1d"))
        assertFalse(until { it.occurredAt != null && it.earlierToday.isEmpty() }.isToday)
        // Still today, three hours earlier: the line comes back.
        vm.setOccurredAt(clock.now() - kotlin.time.Duration.parse("3h"))
        assertTrue(until { it.earlierToday.isNotEmpty() }.isToday)
    }
}
