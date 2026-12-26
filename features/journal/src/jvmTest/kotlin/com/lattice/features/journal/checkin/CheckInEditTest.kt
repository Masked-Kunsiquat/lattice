package com.lattice.features.journal.checkin

import androidx.lifecycle.SavedStateHandle
import androidx.room.useReaderConnection
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.journal.TestViewModels
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.photos.STAGED_PHOTOS_KEY
import com.lattice.features.journal.photos.toSaved
import com.lattice.features.journal.saving.SaveMarker
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout

/** The check-in screen editing a saved check-in (#162). */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckInEditTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var trackers: TrackerRepository
    private lateinit var store: InMemoryPhotoStore
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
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

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun <T> ok(r: DataResult<T>): T = (r as DataResult.Success).data

    private fun trackerId(tag: String): Long = await { trackers.all().first().single { it.tag == tag }.id }

    private fun edit(id: Long, extra: Map<String, Any?> = emptyMap()): CheckInViewModel = edit(SavedStateHandle(mapOf(CHECKIN_ENTRY_ARG to id) + extra))

    private fun edit(handle: SavedStateHandle): CheckInViewModel =
        CheckInViewModel(journal, trackers, people, store, handle, clock, SaveMoments(journal, InMemoryReminderSettings(), clock)).also {
            vms.track(it)
            it.state.onEach { }.launchIn(scope)
        }

    private fun CheckInViewModel.until(pred: (CheckInUiState) -> Boolean): CheckInUiState = await { state.first(pred) }

    /** Read, with the board and people in. */
    private fun CheckInViewModel.loaded(): CheckInUiState = until { it.timeEditable && it.face != null && it.board.isNotEmpty() }

    private fun item(id: Long) = await { journal.item(id).first()!! }

    private fun contacts(id: Long): Set<String> = await {
        db.useReaderConnection { c ->
            c.usePrepared("SELECT person_id, mode FROM entry_contacts WHERE entry_id = $id") { s ->
                buildSet { while (s.step()) add("${s.getLong(0)}:${if (s.isNull(1)) "-" else s.getText(1)}") }
            }
        }
    }

    @Test fun anEditLoadsWhatWasSaved() {
        val coffee = trackerId("coffee")
        val walk = trackerId("walk")
        val sleep = trackerId("sleep")
        val sam = await { ok(people.create("Sam", "sam")) }
        val photo = ok(await { store.add(byteArrayOf(1)) })
        val ref = PhotoRef(photo.fileName, photo.width, photo.height)
        val at = clock.now() - 3.hours
        val id = await {
            ok(
                journal.saveEntry(
                    null,
                    EntryDraft(
                        "a quiet one",
                        Mood(Face.GOOD.valence, EnergyStep.HIGH.energy),
                        at,
                        photos = listOf(ref),
                        // Two taps on one count tracker (as Daylio writes them) and two values.
                        taps = listOf(
                            TrackerTap(coffee, 2.0),
                            TrackerTap(coffee, null),
                            TrackerTap(walk, null),
                            TrackerTap(sleep, 6.0),
                            TrackerTap(sleep, 7.5),
                        ),
                        with = listOf(WithPerson(sam, ContactMode.CALL)),
                    ),
                ),
            )
        }
        val s = edit(id).loaded()
        assertTrue(s.editing)
        assertFalse(s.changed)
        assertEquals(Face.GOOD, s.face)
        assertEquals(EnergyStep.HIGH, s.energy)
        assertEquals(3, s.board.single { it.id == coffee }.count)
        assertTrue(s.board.single { it.id == walk }.active)
        assertEquals(7.5, s.board.single { it.id == sleep }.value)
        val chip = s.people.single { it.id == sam }
        assertTrue(chip.selected)
        assertEquals(ContactMode.CALL, chip.mode)
        assertEquals("a quiet one", s.note)
        assertEquals(listOf(ref), s.photos)
        assertEquals(at, s.occurredAt)
        assertTrue(s.earlierToday.isEmpty(), "\"Today so far\" is hidden while editing")
    }

    /** The picker's choice can arrive before the check-in is read (the app was killed behind it): it is applied after (#199). */
    @Test fun aPickersChoiceWaitsForTheRead() {
        val sam = await { ok(people.create("Sam", "sam")) }
        val zoe = await { ok(people.create("Zoe", "zoe")) }
        val id = await {
            ok(journal.saveEntry(null, EntryDraft("", Mood(Face.GOOD.valence, null), with = listOf(WithPerson(sam, ContactMode.CALL)))))
        }
        val vm = edit(id)
        await { vm.setPeople(listOf(sam, zoe)) }
        val s = vm.until { st -> st.people.any { it.id == zoe && it.selected } }
        assertEquals(ContactMode.CALL, s.people.single { it.id == sam }.mode)
        assertTrue(s.changed)
        vm.save()
        vm.until { it.saved }
        assertEquals(setOf("$sam:call", "$zoe:-"), contacts(id))
    }

    /** Review focus: an edit that changes only the note loses nothing the screen didn't show. */
    @Test fun aNoteOnlyEditKeepsEverythingElse() {
        val walk = trackerId("walk")
        val sam = await { ok(people.create("Sam", "sam")) }
        val mood = Mood(0.3, 0.2) // not a face's or a step's value
        val id =
            await {
                ok(
                    journal.saveEntry(
                        null,
                        EntryDraft("first", mood, taps = listOf(TrackerTap(walk, null)), with = listOf(WithPerson(sam, ContactMode.IN_PERSON))),
                    ),
                )
            }
        // Since then, walk left the board and Sam was archived.
        await { ok(trackers.setArchived(walk, true)) }
        await { ok(people.setArchived(sam, true)) }

        val vm = edit(id)
        val s = vm.until { st -> st.face != null && st.board.any { it.id == walk } && st.people.any { it.id == sam } }
        assertTrue(s.board.single { it.id == walk }.active, "the off-board tile shows, marked")
        assertTrue(s.people.single { it.id == sam }.selected, "the archived person shows, marked")
        vm.setNote("second")
        assertTrue(vm.until { it.note == "second" }.changed)
        vm.save()
        val saved = vm.until { it.saved || it.error != null }
        assertTrue(saved.saved)
        assertNull(saved.moment, "no save moment after an edit")

        val after = item(id)
        assertEquals("second", after.text)
        assertEquals(mood, after.mood)
        assertEquals(listOf(walk), after.trackers.map { it.trackerId })
        assertEquals(EventSource.TAP, after.trackers.single().source)
        assertEquals(setOf("$sam:in_person"), contacts(id))
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    @Test fun unmarkingATrackerAndAPersonRemovesThem() {
        val walk = trackerId("walk")
        val coffee = trackerId("coffee")
        val sam = await { ok(people.create("Sam", "sam")) }
        val ada = await { ok(people.create("Ada", "ada")) }
        val id = await {
            ok(
                journal.saveEntry(
                    null,
                    EntryDraft(
                        "",
                        Mood(0.5, null),
                        taps = listOf(TrackerTap(walk, null), TrackerTap(coffee, 1.0)),
                        with = listOf(WithPerson(sam, null), WithPerson(ada, null)),
                    ),
                ),
            )
        }
        val vm = edit(id)
        vm.until { st -> st.face != null && st.people.size == 2 && st.board.isNotEmpty() }
        vm.tapTracker(walk)
        vm.toggleWith(sam)
        vm.setNote("#tea @sam")
        vm.until { st -> st.note == "#tea @sam" && !st.board.single { it.id == walk }.active && st.people.none { it.id == sam && it.selected } }
        vm.save()
        assertTrue(vm.until { it.saved || it.error != null }.saved)
        val after = item(id)
        assertEquals(setOf("coffee:tap", "tea:text"), after.trackers.map { "${it.tag}:${it.source.name.lowercase()}" }.toSet())
        assertEquals(listOf(ada), after.withPeople.map { it.id })
        assertEquals(listOf(sam), after.mentioned.map { it.id })
    }

    @Test fun movingTheTimeMovesTheDate() {
        val id = await { ok(journal.saveEntry(null, EntryDraft("", Mood(0.5, null)))) }
        val vm = edit(id)
        vm.loaded()
        val yesterday = clock.now() - 24.hours
        vm.setOccurredAt(yesterday)
        val moved = vm.until { it.occurredAt == yesterday }
        assertTrue(moved.changed)
        assertFalse(moved.isToday)
        vm.save()
        vm.until { it.saved }
        assertEquals(yesterday, item(id).occurredAt)
        assertEquals(kotlinx.datetime.LocalDate(2026, 12, 3), item(id).localDate)
    }

    @Test fun aRestoredEditDraftWins() {
        val id = await { ok(journal.saveEntry(null, EntryDraft("saved", Mood(0.5, null)))) }
        val handle = SavedStateHandle(mapOf(CHECKIN_ENTRY_ARG to id))
        val first = edit(handle)
        first.loaded()
        first.setNote("unsaved")
        first.selectFace(Face.AWFUL)
        val kept = await {
            while (handle.get<String>("checkin_draft")?.contains("unsaved") != true) delay(5)
            handle.get<String>("checkin_draft")
        }

        val second = edit(SavedStateHandle(mapOf(CHECKIN_ENTRY_ARG to id, "checkin_draft" to kept)))
        val s = second.until { it.timeEditable && it.note == "unsaved" }
        assertEquals(Face.AWFUL, s.face)
        assertTrue(s.changed)
        assertEquals("saved", item(id).text)
    }

    @Test fun anUnchangedEditIsNotChangedAndKeepsNoDraft() {
        val id = await { ok(journal.saveEntry(null, EntryDraft("saved", Mood(0.5, null)))) }
        val handle = SavedStateHandle(mapOf(CHECKIN_ENTRY_ARG to id))
        val vm = edit(handle)
        assertFalse(vm.loaded().changed)
        vm.setNote("x")
        vm.until { it.changed }
        vm.setNote("saved")
        assertFalse(vm.until { it.note == "saved" }.changed)
        assertNull(
            await {
                while (handle.get<String>("checkin_draft") != null) delay(5)
                handle.get<String>("checkin_draft")
            },
        )
    }

    /** Review focus: a restored edit's save marker is dropped, never looked up (it could match another check-in). */
    @Test fun aRestoredEditMarkerUnlocksWithoutALookup() {
        val id = await { ok(journal.saveEntry(null, EntryDraft("same", Mood(0.5, null)), EntryKind.CHECKIN)) }
        // A new check-in with the same note and face, created after the marker's start: a lookup would find it.
        val since = clock.now().toEpochMilliseconds()
        await { ok(journal.saveEntry(null, EntryDraft("same", Mood(0.5, null)), EntryKind.CHECKIN)) }
        val marker = SaveMarker(since, "same".hashCode(), 0.5, null).encode()
        val handle = SavedStateHandle(mapOf(CHECKIN_ENTRY_ARG to id, "checkin_saving" to marker))
        val vm = edit(handle)
        val s = vm.loaded()
        assertFalse(s.saved)
        assertTrue(s.canSave)
        assertNull(handle.get<String>("checkin_saving"))
        vm.save()
        assertTrue(vm.until { it.saved }.saved)
        assertNull(handle.get<String>("checkin_saving"), "an edit keeps no marker")
        assertEquals(2, await { journal.timeline().first() }.size)
    }

    @Test fun deleteRemovesTheEntry() {
        val id = await { ok(journal.saveEntry(null, EntryDraft("", Mood(0.5, null)))) }
        val vm = edit(id)
        vm.loaded()
        vm.delete()
        assertTrue(vm.until { it.deleted }.deleted)
        assertNull(await { journal.item(id).first() })
    }

    @Test fun aMissingEntryIsNotFound() {
        assertTrue(edit(999L).until { it.notFound }.notFound)
    }

    @Test fun anEditSavedAfterTheEntryWasDeletedShowsAnError() {
        val id = await { ok(journal.saveEntry(null, EntryDraft("", Mood(0.5, null)))) }
        val vm = edit(id)
        vm.loaded()
        await { ok(journal.delete(id)) }
        vm.save()
        val s = vm.until { it.saved || it.error != null }
        assertFalse(s.saved)
        assertTrue(await { journal.timeline().first() }.isEmpty(), "nothing is written back")
    }

    /** Review focus: only people the check-in was already with may be archived and kept. */
    @Test fun someoneArchivedDuringTheEditIsLeftOut() {
        val sam = await { ok(people.create("Sam", "sam")) }
        val ada = await { ok(people.create("Ada", "ada")) }
        val id = await { ok(journal.saveEntry(null, EntryDraft("", Mood(0.5, null), with = listOf(WithPerson(sam, null))))) }
        await { ok(people.setArchived(sam, true)) }
        val vm = edit(id)
        vm.until { st -> st.face != null && st.people.any { it.id == ada } && st.people.any { it.id == sam } }
        vm.toggleWith(ada)
        vm.until { st -> st.people.any { it.id == ada && it.selected } }
        await { ok(people.setArchived(ada, true)) }
        vm.until { st -> st.people.none { it.id == ada } }
        vm.save()
        assertTrue(vm.until { it.saved || it.error != null }.saved)
        assertEquals(listOf(sam), item(id).withPeople.map { it.id })
    }

    @Test fun aStagedPhotoRestoreKeepsTheEntrysOwnPhotos() {
        val own = PhotoRef("own-photo", 10, 10)
        val id = await { ok(journal.saveEntry(null, EntryDraft("", Mood(0.5, null), clock.now()))) }
        // The entry's own photo row names a file the store can't confirm right now: it is never dropped.
        await { ok(journal.saveEntry(id, EntryDraft("", Mood(0.5, null), photos = listOf(own), taps = emptyList(), with = emptyList()))) }
        val added = ok(await { store.add(byteArrayOf(2)) })
        val staged = PhotoRef(added.fileName, added.width, added.height)
        val vm = edit(id, mapOf(STAGED_PHOTOS_KEY to listOf(own, staged).toSaved(), "checkin_draft" to """{"face":"GOOD","note":""}"""))
        assertEquals(listOf(own, staged), vm.until { it.timeEditable && it.photos.size == 2 }.photos)
    }
}
