package com.lattice.features.journal.form

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.MomentLine
import com.lattice.core.data.time.AppClock
import com.lattice.features.journal.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone

/** A new entry's form: what each part does, and what a save writes. */
class EntryFormViewModelTest : EntryFormTest() {
    private fun vm() = form().also { it.ready() }

    // --- Every part is optional ---

    @Test fun nothingAtAllCannotBeSaved() {
        val vm = vm()
        assertFalse(vm.state.value.canSave)
        vm.setText("   ")
        vm.save()
        assertFalse(vm.until { it.text == "   " }.canSave)
        assertTrue(entries().isEmpty())
    }

    @Test fun eachPartAloneCanBeSaved() {
        val walk = trackerId("walk")
        val sam = person("Sam")
        val parts: List<(EntryFormViewModel) -> Unit> = listOf(
            { it.selectFace(Face.GOOD) },
            { it.setText("words") },
            { it.tapTracker(walk) },
            { it.toggleWith(sam) },
            { it.addPhotos(listOf(source(1))) },
        )
        parts.forEachIndexed { n, part ->
            val vm = vm()
            part(vm)
            assertTrue(vm.saveAndWait().saved, "part $n")
        }
        assertEquals(parts.size, entries().size)
        assertEquals(1, entries().count { it.mood != null })
    }

    /** Every save writes the one kind left (#180). */
    @Test fun aFaceAloneWritesOnlyAMood() {
        assertTrue(form(FormStart(face = Face.GOOD)).saveAndWait().saved)
        val item = entries().single()
        assertEquals(Mood(0.5, null), item.mood)
        assertTrue(item.trackers.isEmpty() && item.withPeople.isEmpty() && item.photos.isEmpty())
        assertEquals("", item.text)
        assertEquals(EntryKind.ENTRY, item.kind)
    }

    /** A second tap on the chosen face takes the mood back, and its energy with it. */
    @Test fun tappingTheChosenFaceClearsTheMoodAndItsEnergy() {
        val vm = vm()
        vm.setText("words")
        vm.selectFace(Face.GOOD)
        vm.selectEnergy(EnergyStep.HIGH)
        assertEquals(EnergyStep.HIGH, vm.until { it.energy != null }.energy)
        vm.selectFace(Face.GOOD)
        assertNull(vm.until { it.face == null }.energy)
        vm.selectEnergy(EnergyStep.LOW)
        assertTrue(vm.saveAndWait().saved)
        assertNull(entries().single().mood)
    }

    @Test fun energyIsAFixedPoint() {
        val vm = vm()
        vm.selectFace(Face.GOOD)
        vm.selectEnergy(EnergyStep.LOW)
        assertTrue(vm.saveAndWait().saved)
        assertEquals(Mood(0.5, -1.0), entries().single().mood)
    }

    // --- Trackers ---

    @Test fun aCountAddsUpAndALongPressDropsIt() {
        val vm = vm()
        val coffee = trackerId("coffee")
        repeat(3) { vm.tapTracker(coffee) }
        vm.until { st -> st.board.single { it.id == coffee }.count == 3 }
        vm.resetTracker(coffee)
        vm.until { st -> !st.board.single { it.id == coffee }.tapped }
        repeat(2) { vm.tapTracker(coffee) }
        assertTrue(vm.saveAndWait().saved)
        val event = entries().single().trackers.single()
        assertEquals(2.0, event.value)
        assertEquals("coffee", event.tag)
    }

    @Test fun aToggleFlipsOnAndOff() {
        val vm = vm()
        val walk = trackerId("walk")
        vm.tapTracker(walk)
        vm.until { st -> st.board.single { it.id == walk }.active }
        vm.tapTracker(walk)
        vm.until { st -> !st.board.single { it.id == walk }.active }
    }

    @Test fun aValueIsStoredAndAnythingButANumberClearsIt() {
        val vm = vm()
        val sleep = vm.state.value.board.first { it.kind == TrackerKind.VALUE }.id
        fun valueIs(v: Double?) = vm.until { s -> s.board.first { it.id == sleep }.value == v }
        // Each step is seen before the next, so a null at the end cannot be one left from before.
        for (cleared in listOf(null, Double.POSITIVE_INFINITY, Double.NaN)) {
            vm.setTrackerValue(sleep, 7.5)
            valueIs(7.5)
            vm.setTrackerValue(sleep, cleared)
            valueIs(null)
        }
        vm.setTrackerValue(sleep, 6.5)
        assertTrue(vm.saveAndWait().saved)
        assertEquals(6.5, entries().single().trackers.single().value)
    }

    @Test fun earlierTodayListsWhatEarlierEntriesLogged() {
        val vm = vm()
        val coffee = trackerId("coffee")
        val walk = trackerId("walk")
        saved(EntryDraft("", Mood(0.5, null), taps = listOf(TrackerTap(coffee, 2.0), TrackerTap(walk, null))))
        val s = vm.until { it.earlierToday.size == 2 }
        assertEquals(mapOf(coffee to 2.0, walk to null), s.earlierToday.associate { it.id to it.amount })
        // A count's day so far adds this form's taps; the tile counts only this form's.
        vm.tapTracker(coffee)
        val tapped = vm.until { it.board.first { t -> t.id == coffee }.count == 1 }
        assertEquals(3.0, tapped.earlierToday.first { it.id == coffee }.amount)
        assertTrue(vm.saveAndWait().saved)
        // Saved on its own: the earlier entry keeps its 2, this one has 1.
        assertEquals(setOf<Double?>(2.0, 1.0), entries().map { e -> e.trackers.single { it.trackerId == coffee }.value }.toSet())
    }

    @Test fun earlierTodayIsHiddenForAnotherDay() {
        val vm = vm()
        saved(EntryDraft("", null, taps = listOf(TrackerTap(trackerId("coffee"), 2.0))))
        vm.until { it.earlierToday.isNotEmpty() }
        vm.setOccurredAt(clock.now() - 1.days)
        assertFalse(vm.until { it.occurredAt != null && it.earlierToday.isEmpty() }.isToday)
        // Still today, three hours earlier: the line comes back.
        vm.setOccurredAt(clock.now() - 3.hours)
        assertTrue(vm.until { it.earlierToday.isNotEmpty() }.isToday)
    }

    private class MovingClock(var at: Instant) : AppClock {
        override fun now() = at
        override fun timeZone() = TimeZone.UTC
    }

    @Test fun earlierTodayTurnsOverAtMidnightWhileOpen() {
        val late = MovingClock(Instant.parse("2026-12-03T23:59:59.800Z"))
        saved(EntryDraft("", null, taps = listOf(TrackerTap(trackerId("coffee"), 2.0))))
        val vm = form(clock = late)
        assertTrue(vm.ready().earlierToday.isEmpty())
        // Midnight passes with the screen open and untouched: no tap, no resume.
        late.at = clock.now()
        assertEquals(2.0, vm.until { it.earlierToday.isNotEmpty() }.earlierToday.single().amount)
    }

    @Test fun earlierTodayFollowsTheDayOnAResume() {
        val late = MovingClock(Instant.parse("2026-12-03T23:59:00Z"))
        val vm = form(clock = late)
        saved(EntryDraft("", null, taps = listOf(TrackerTap(trackerId("coffee"), 2.0))))
        assertTrue(vm.ready().earlierToday.isEmpty())
        late.at = clock.now()
        vm.refreshDay()
        assertEquals(2.0, vm.until { it.earlierToday.isNotEmpty() }.earlierToday.single().amount)
    }

    // --- People ---

    /** Ari, Bea, Cora (the recent three) and Dana (beyond them), in repository order. */
    private fun fourPeople(): List<Long> = listOf("Ari", "Bea", "Cora", "Dana").map(::person)

    private fun EntryFormUiState.names() = people.map { it.name }

    @Test fun threePeopleShowAndAnyoneMarkedBeyondThem() {
        val dana = fourPeople().last()
        val vm = vm()
        assertEquals(listOf("Ari", "Bea", "Cora"), vm.until { it.people.size == 3 }.names())
        vm.toggleWith(dana)
        assertEquals(listOf("Ari", "Bea", "Cora", "Dana"), vm.until { it.people.size == 4 }.names())
    }

    @Test fun archivedPeopleAreHidden() {
        val ari = fourPeople().first()
        await { ok(people.setArchived(ari, true)) }
        assertEquals(listOf("Bea", "Cora", "Dana"), vm().until { it.people.size == 3 && it.people.none { p -> p.id == ari } }.names())
    }

    @Test fun contactIsStoredWithItsMode() {
        val sam = person("Sam")
        val vm = vm()
        vm.toggleWith(sam)
        vm.setMode(sam, ContactMode.IN_PERSON)
        assertTrue(vm.saveAndWait().saved)
        assertEquals(mapOf<Long, ContactMode?>(sam to ContactMode.IN_PERSON), await { journal.contactModes(entries().single().id).first() })
    }

    @Test fun unmarkingSomeoneForgetsTheirMode() {
        val sam = person("Sam")
        val vm = vm()
        vm.toggleWith(sam)
        vm.setMode(sam, ContactMode.CALL)
        vm.toggleWith(sam)
        vm.until { st -> st.people.any { it.id == sam && !it.selected } }
        vm.toggleWith(sam)
        assertNull(vm.until { st -> st.people.any { it.id == sam && it.selected } }.people.single { it.id == sam }.mode)
    }

    /** "A mention is never contact", now that the same form writes both. */
    @Test fun aNameInTheTextIsAMentionAndNotContact() {
        val sam = person("Sam")
        val ada = person("Ada")
        val vm = vm()
        vm.setText("Thinking of @sam")
        vm.toggleWith(ada)
        assertTrue(vm.saveAndWait().saved)
        val item = entries().single()
        assertEquals(listOf(sam), item.mentioned.map { it.id })
        assertEquals(listOf(ada), item.withPeople.map { it.id })
    }

    @Test fun someoneDeletedOrArchivedSinceTheyWereMarkedIsLeftOut() {
        val (sam, ada, zoe) = listOf("Sam", "Ada", "Zoe").map(::person)
        val vm = vm()
        vm.until { it.people.size == 3 }
        listOf(sam, ada, zoe).forEach(vm::toggleWith)
        // People opens above the form; Sam is deleted there, and Zoe archived.
        await { ok(people.delete(sam)) }
        await { ok(people.setArchived(zoe, true)) }
        vm.until { it.people.size == 1 }
        assertTrue(vm.saveAndWait().saved)
        assertEquals(listOf(ada), entries().single().withPeople.map { it.id })
    }

    /** Someone was the whole entry, and is deleted before the save: nothing empty is written (CodeRabbit on #225). */
    @Test fun anEntryWhoseOnlyPersonIsGoneIsNotSaved() {
        val sam = person("Sam")
        val handle = SavedStateHandle()
        val vm = form(handle = handle)
        vm.toggleWith(sam)
        vm.until { it.canSave && it.people.size == 1 }
        await { ok(people.delete(sam)) }
        val s = vm.saveAndWait()
        assertEquals("That person isn't in your people any more, so there's nothing to save.", s.error.english())
        assertFalse(s.saved || s.canSave)
        assertTrue(s.editable)
        assertTrue(entries().isEmpty())
        assertNull(handle.get<String>(FORM_SAVING_KEY))
    }

    /** The picker hands back everyone ticked (#199): the rest are unmarked, and those kept keep their mode. */
    @Test fun thePickersChoiceReplacesWhoIsMarked() {
        val (ari, bea, _, dana) = fourPeople()
        val vm = vm()
        vm.toggleWith(ari)
        vm.toggleWith(bea)
        vm.setMode(bea, ContactMode.CALL)
        await { vm.setPeople(listOf(bea, dana)) }
        val st = vm.until { s -> s.people.any { it.id == dana && it.selected } }
        assertEquals(mapOf(bea to ContactMode.CALL, dana to null), st.people.filter { it.selected }.associate { it.id to it.mode })
        await { vm.setPeople(emptyList()) }
        vm.until { s -> s.people.none { it.selected } }
    }

    @Test fun aPickedPersonStaysOnTheChipsUnlessArchived() {
        val (ari, _, _, dana) = fourPeople()
        val vm = vm()
        await { vm.setPeople(listOf(ari, dana)) }
        vm.toggleWith(dana)
        vm.toggleWith(ari)
        assertEquals(listOf("Ari", "Bea", "Cora", "Dana"), vm.until { s -> s.people.size == 4 && s.people.none { it.selected } }.names())
        await { ok(people.setArchived(dana, true)) }
        assertEquals(listOf("Ari", "Bea", "Cora"), vm.until { it.people.size == 3 }.names())
    }

    // --- Time ---

    /** CodeRabbit on #181: before the first emission the chips are live, so the state starts in the clock's zone. */
    @Test fun theFirstFrameHasTheClocksZoneAndWhatTheFormWasOpenedWith() {
        val berlin = TimeZone.of("Europe/Berlin")
        val zoned = object : AppClock {
            override fun now() = Instant.parse("2026-12-03T10:00:00Z")
            override fun timeZone() = berlin
        }
        val s = form(FormStart(text = "tea", face = Face.GOOD, writing = true), clock = zoned).state.value
        assertEquals(berlin, s.zone)
        assertEquals("tea", s.text)
        assertEquals(Face.GOOD, s.face)
    }

    @Test fun aFormOpenedFromAFaceFollowsTheClock() {
        val moving = MovingClock(clock.now() - 1.hours)
        val vm = form(FormStart(face = Face.GOOD), clock = moving)
        assertNull(vm.ready().occurredAt)
        moving.at = clock.now()
        assertTrue(vm.saveAndWait().saved)
        assertEquals(clock.now(), entries().single().occurredAt)
    }

    /** Something begun before midnight and finished after it stays on the day it was begun, across a kill too. */
    @Test fun aFormOpenedForWritingKeepsTheTimeItWasOpened() {
        val begun = Instant.parse("2026-12-03T23:50:00Z")
        val moving = MovingClock(begun)
        val handle = SavedStateHandle()
        form(FormStart(writing = true), handle, clock = moving).setText("late thoughts")
        handle.awaitDraft { it != null }
        moving.at = clock.now()
        val vm = form(FormStart(writing = true), handle, clock = moving)
        assertEquals(begun, vm.until { it.text.isNotEmpty() }.occurredAt)
        assertTrue(vm.saveAndWait().saved)
        assertEquals(LocalDate(2026, 12, 3), entries().single().localDate)
    }

    @Test fun aMovedEntryLandsOnItsDay() {
        val at = Instant.parse("2026-12-03T19:30:00Z")
        val vm = form(FormStart(face = Face.GOOD))
        vm.setOccurredAt(at)
        assertTrue(vm.until { it.occurredAt == at }.changed, "a moved time asks before discarding")
        assertEquals(LocalDateTime(2026, 12, 3, 19, 30), vm.saveAndWait().moment?.at)
        val item = entries().single()
        assertEquals(at, item.occurredAt)
        assertEquals(LocalDate(2026, 12, 3), item.localDate)
    }

    // --- What leaving asks about ---

    @Test fun whatTheFormWasOpenedWithIsNotAskedAbout() {
        val sam = person("Sam")
        assertFalse(form(FormStart(face = Face.GOOD)).ready().changed)
        val fromToday = form(FormStart(withPerson = sam))
        assertFalse(fromToday.until { s -> s.people.any { it.selected } }.changed)
        assertFalse(writing().ready().changed)
        // Except the text: the composer has let go of it.
        assertTrue(form(FormStart(text = "tea", writing = true)).ready().changed)
    }

    @Test fun anythingAddedIsAskedAbout() {
        val sam = person("Sam")
        val ada = person("Ada")
        val walk = trackerId("walk")
        val additions: List<(EntryFormViewModel) -> Unit> = listOf(
            { it.selectEnergy(EnergyStep.HIGH) },
            { it.setText("a") },
            { it.tapTracker(walk) },
            { it.toggleWith(ada) },
            { it.setMode(sam, ContactMode.CALL) },
            { it.addPhotos(listOf(source(1))) },
        )
        additions.forEachIndexed { n, add ->
            val vm = form(FormStart(face = Face.GOOD, withPerson = sam)).also { it.ready() }
            assertFalse(vm.state.value.changed)
            add(vm)
            assertTrue(vm.until { it.changed }.changed, "addition $n")
        }
    }

    // --- Saving ---

    @Test fun aFailedSaveShowsItAndCanBeTriedAgain() {
        val vm = vm()
        vm.selectFace(Face.GOOD)
        vm.setTrackerValue(9_999L, 1.0) // no such tracker: the event's foreign key fails
        assertFalse(vm.saveAndWait().saved)
        assertTrue(entries().isEmpty())
        vm.resetTracker(9_999L)
        vm.until { it.canSave && it.error != null }
        vm.save()
        assertNull(vm.until { it.saved }.error)
        assertEquals(1, entries().size)
    }

    @Test fun savingTwiceWritesOnce() {
        val vm = form(FormStart(face = Face.GOOD)).also { it.ready() }
        vm.save()
        vm.save()
        val s = vm.until { it.saved }
        vm.save()
        assertEquals(s.savedId, entries().single().id)
    }

    /** A new entry brings its save moment (#125): its face, its time, its line and the offer. */
    @Test fun aNewEntryShowsTheMoment() {
        val m = assertNotNull(form(FormStart(face = Face.GOOD)).saveAndWait().moment)
        assertEquals(Face.GOOD, m.face)
        assertEquals(LocalDateTime(2026, 12, 4, 12, 0), m.at)
        assertEquals(MomentLine.ThisWeek(1), m.line)
        assertTrue(m.offer)
        assertNull(assertNotNull(writing().also { it.setText("a quiet day") }.saveAndWait().moment).face, "no mood, no face")
    }
}
