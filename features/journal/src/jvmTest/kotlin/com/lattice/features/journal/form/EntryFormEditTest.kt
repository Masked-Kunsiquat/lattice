package com.lattice.features.journal.form

import androidx.lifecycle.SavedStateHandle
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.features.journal.saving.SaveMarker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** The form on a saved entry (#162, #180): what it shows, what an edit keeps, and Delete. */
class EntryFormEditTest : EntryFormTest() {
    private fun contacts(id: Long) = await { journal.contactModes(id).first() }

    @Test fun anEditLoadsWhatWasSaved() {
        val coffee = trackerId("coffee")
        val walk = trackerId("walk")
        val sleep = trackerId("sleep")
        val sam = person("Sam")
        val ref = stored(1)
        val at = clock.now() - 3.hours
        val id = saved(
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
        )
        val s = edit(id).until { !it.loading && it.board.isNotEmpty() && it.people.isNotEmpty() }
        assertTrue(s.editing)
        assertFalse(s.changed)
        assertEquals(Face.GOOD, s.face)
        assertEquals(EnergyStep.HIGH, s.energy)
        assertEquals(3, s.board.single { it.id == coffee }.count)
        assertTrue(s.board.single { it.id == walk }.active)
        assertEquals(7.5, s.board.single { it.id == sleep }.value)
        assertEquals(PersonChip(sam, "Sam", selected = true, mode = ContactMode.CALL), s.people.single())
        assertEquals("a quiet one", s.text)
        assertEquals(listOf(ref), s.photos)
        assertEquals(at, s.occurredAt)
        assertTrue(s.earlierToday.isEmpty(), "\"Today so far\" is hidden while editing")
    }

    /** Text first only when there is text and nothing to hide behind the button. */
    @Test fun whatAnEntryHoldsDecidesTheOrder() {
        val walk = trackerId("walk")
        val sam = person("Sam")
        fun writing(draft: EntryDraft) = edit(saved(draft)).until { !it.loading }.writing
        assertTrue(writing(EntryDraft("words", null)))
        assertTrue(writing(EntryDraft("words", Mood(0.5, null))))
        assertFalse(writing(EntryDraft("words", null, taps = listOf(TrackerTap(walk, null)))))
        assertFalse(writing(EntryDraft("words", null, with = listOf(WithPerson(sam, null)))))
        assertFalse(writing(EntryDraft("", Mood(0.5, null))))
        // A tracker or a name written in the text is part of the text.
        assertTrue(writing(EntryDraft("#walk with @sam", null)))
    }

    /** An edit of only the text loses nothing: not the exact mood, nor what has since left the board or been archived. */
    @Test fun aTextOnlyEditKeepsEverythingElse() {
        val walk = trackerId("walk")
        val sam = person("Sam")
        val mood = Mood(0.3, 0.2) // not a face's or a step's value
        val id = saved(EntryDraft("first", mood, taps = listOf(TrackerTap(walk, null)), with = listOf(WithPerson(sam, ContactMode.IN_PERSON))))
        await { ok(trackers.setArchived(walk, true)) }
        await { ok(people.setArchived(sam, true)) }

        val vm = edit(id)
        val s = vm.until { st -> st.board.any { it.id == walk } && st.people.any { it.id == sam } }
        assertTrue(s.board.single { it.id == walk }.active, "the off-board tile shows, marked")
        assertTrue(s.people.single { it.id == sam }.selected, "the archived person shows, marked")
        vm.setText("second")
        assertTrue(vm.until { it.text == "second" }.changed)
        val done = vm.saveAndWait()
        assertTrue(done.saved)
        assertEquals(id, done.savedId)
        assertNull(done.moment, "no save moment after an edit")

        val after = item(id)
        assertEquals("second", after.text)
        assertEquals(mood, after.mood)
        assertEquals(listOf(walk to EventSource.TAP), after.trackers.map { it.trackerId to it.source })
        assertEquals(mapOf<Long, ContactMode?>(sam to ContactMode.IN_PERSON), contacts(id))
        assertEquals(1, entries().size)
    }

    /** Away from the face and back to it: the stored value again, not the face's own. */
    @Test fun returningToTheFaceAsReadKeepsTheExactMood() {
        val id = saved(EntryDraft("a", Mood(0.3, null)))
        val vm = edit(id)
        vm.ready()
        vm.selectFace(Face.AWFUL)
        vm.until { it.changed }
        vm.selectFace(Face.nearest(0.3))
        vm.until { !it.changed }
        vm.setText("b")
        assertTrue(vm.saveAndWait().saved)
        assertEquals(Mood(0.3, null), item(id).mood)
    }

    /** What the old screens couldn't do: a mood taken back, and a tracker and a person added to something only written. */
    @Test fun anyPartCanBeAddedOrTakenAway() {
        val walk = trackerId("walk")
        val sam = person("Sam")
        val id = saved(EntryDraft("words", Mood(0.5, 1.0)))
        val vm = edit(id)
        vm.ready()
        vm.selectFace(Face.GOOD)
        vm.tapTracker(walk)
        vm.toggleWith(sam)
        assertTrue(vm.saveAndWait().saved)
        val after = item(id)
        assertNull(after.mood)
        assertEquals(listOf(walk), after.trackers.map { it.trackerId })
        assertEquals(listOf(sam), after.withPeople.map { it.id })
    }

    /** A check-in from v0.4.0 can lose its mood, and is then stored as an entry: that version refuses a check-in without one. */
    @Test fun anOldCheckInCanLoseItsMood() {
        val id = saved(EntryDraft("words", Mood(0.5, null)))
        await { db.useWriterConnection { it.execSQL("UPDATE entries SET kind = 'checkin'") } }
        assertEquals(EntryKind.CHECKIN, item(id).kind)
        val vm = edit(id)
        vm.ready()
        vm.selectFace(Face.GOOD)
        assertTrue(vm.saveAndWait().saved)
        assertNull(item(id).mood)
        assertEquals(EntryKind.ENTRY, item(id).kind)
    }

    @Test fun emptyingAnEntryCannotBeSaved() {
        val vm = edit(saved(EntryDraft("words", null)))
        vm.ready()
        vm.setText("")
        assertFalse(vm.until { it.text.isEmpty() }.canSave)
    }

    /** The picker's choice can arrive before the entry is read (the app was killed behind it): it is applied after (#199). */
    @Test fun aPickersChoiceWaitsForTheRead() {
        val sam = person("Sam")
        val zoe = person("Zoe")
        val id = saved(EntryDraft("", Mood(Face.GOOD.valence, null), with = listOf(WithPerson(sam, ContactMode.CALL))))
        val vm = edit(id)
        await { vm.setPeople(listOf(sam, zoe)) }
        assertTrue(vm.until { st -> st.people.any { it.id == zoe && it.selected } }.changed)
        assertTrue(vm.saveAndWait().saved)
        assertEquals(mapOf(sam to ContactMode.CALL, zoe to null), contacts(id))
    }

    @Test fun unmarkingATrackerAndAPersonRemovesThem() {
        val walk = trackerId("walk")
        val coffee = trackerId("coffee")
        val sam = person("Sam")
        val ada = person("Ada")
        val id = saved(
            EntryDraft(
                "",
                null,
                taps = listOf(TrackerTap(walk, null), TrackerTap(coffee, 1.0)),
                with = listOf(WithPerson(sam, null), WithPerson(ada, null)),
            ),
        )
        val vm = edit(id)
        vm.ready()
        vm.tapTracker(walk)
        vm.toggleWith(sam)
        vm.setText("#tea @sam")
        assertTrue(vm.saveAndWait().saved)
        val after = item(id)
        assertEquals(setOf("coffee:TAP", "tea:TEXT"), after.trackers.map { "${it.tag}:${it.source}" }.toSet())
        assertEquals(listOf(ada), after.withPeople.map { it.id })
        assertEquals(listOf(sam), after.mentioned.map { it.id })
    }

    /** Only people the entry was already with may be archived and kept. */
    @Test fun someoneArchivedDuringTheEditIsLeftOut() {
        val sam = person("Sam")
        val ada = person("Ada")
        val id = saved(EntryDraft("", null, with = listOf(WithPerson(sam, null))))
        await { ok(people.setArchived(sam, true)) }
        val vm = edit(id)
        vm.until { !it.loading && it.people.size == 2 }
        vm.toggleWith(ada)
        await { ok(people.setArchived(ada, true)) }
        vm.until { st -> st.people.none { it.id == ada } }
        assertTrue(vm.saveAndWait().saved)
        assertEquals(listOf(sam), item(id).withPeople.map { it.id })
    }

    @Test fun movingTheTimeMovesTheDate() {
        val id = saved(EntryDraft("", Mood(0.5, null)))
        val vm = edit(id)
        vm.ready()
        val yesterday = clock.now() - 24.hours
        vm.setOccurredAt(yesterday)
        val moved = vm.until { it.occurredAt == yesterday }
        assertTrue(moved.changed)
        assertFalse(moved.isToday)
        assertTrue(vm.saveAndWait().saved)
        assertEquals(yesterday, item(id).occurredAt)
        assertEquals(LocalDate(2026, 12, 3), item(id).localDate)
    }

    // --- Across a background kill ---

    @Test fun aRestoredEditWins() {
        val id = saved(EntryDraft("saved", Mood(0.5, null)))
        val handle = SavedStateHandle()
        val first = edit(id, handle)
        first.ready()
        first.setText("unsaved")
        first.selectFace(Face.AWFUL)
        handle.awaitDraft { it?.contains("unsaved") == true && it.contains("AWFUL") }

        val s = edit(id, handle).until { !it.loading }
        assertEquals("unsaved", s.text)
        assertEquals(Face.AWFUL, s.face)
        assertTrue(s.changed)
        assertEquals("saved", item(id).text)
    }

    @Test fun anUnchangedEditKeepsNoDraft() {
        val handle = SavedStateHandle()
        val vm = edit(saved(EntryDraft("saved", Mood(0.5, null))), handle)
        assertFalse(vm.ready().changed)
        vm.setText("x")
        handle.awaitDraft { it != null }
        vm.setText("saved")
        assertFalse(vm.until { it.text == "saved" }.changed)
        handle.awaitDraft { it == null }
    }

    /** A restored edit's save marker is dropped, never looked up (it could match another entry). */
    @Test fun aRestoredEditUnlocksWithoutALookup() {
        val id = saved(EntryDraft("same", null))
        saved(EntryDraft("same", null)) // created after the marker's start: a lookup would find it
        val marker = SaveMarker(clock.now().toEpochMilliseconds(), "same".hashCode(), null, null).encode()
        val handle = SavedStateHandle(mapOf(FORM_SAVING_KEY to marker))
        val vm = edit(id, handle)
        assertFalse(vm.ready().saved)
        assertNull(handle.get<String>(FORM_SAVING_KEY))
        assertTrue(vm.saveAndWait().saved)
        assertNull(handle.get<String>(FORM_SAVING_KEY), "an edit keeps no marker")
        assertEquals(2, entries().size)
    }

    // --- Delete ---

    @Test fun deleteRemovesTheEntry() {
        val vm = edit(saved(EntryDraft("bye", null)))
        vm.ready()
        vm.delete()
        vm.until { it.deleted }
        assertTrue(entries().isEmpty())
    }

    /** Deleting while a save runs would drop what is being saved, or fail the save. */
    @Test fun deleteAndTypingWaitForTheSave() {
        val id = saved(EntryDraft("first words", null))
        val vm = edit(id)
        vm.ready()
        vm.setText("better words")
        vm.until { it.text == "better words" && it.canSave }
        val gate = CompletableDeferred<Unit>()
        val held = CompletableDeferred<Unit>()
        // Hold the writer so the save waits mid-way.
        val holder = CoroutineScope(Dispatchers.IO).launch {
            db.useWriterConnection {
                held.complete(Unit)
                gate.await()
            }
        }
        try {
            await { held.await() }
            vm.save()
            vm.delete()
            vm.setText("typed while saving")
            assertEquals("better words", vm.until { !it.editable }.text)
        } finally {
            gate.complete(Unit)
            await { holder.join() }
        }
        val done = vm.until { it.saved || it.deleted }
        assertFalse(done.deleted)
        assertEquals("better words", done.text)
        assertEquals("better words", item(id).text)
    }

    @Test fun aMissingEntryIsNotFound() {
        assertTrue(edit(999L).until { it.notFound }.notFound)
    }

    @Test fun anEditSavedAfterItsEntryWasDeletedShowsAnError() {
        val id = saved(EntryDraft("words", null))
        val vm = edit(id)
        vm.ready()
        await { ok(journal.delete(id)) }
        assertFalse(vm.saveAndWait().saved)
        assertTrue(entries().isEmpty(), "nothing is written back")
    }
}
