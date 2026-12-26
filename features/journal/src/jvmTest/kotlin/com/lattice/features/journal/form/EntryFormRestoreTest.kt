package com.lattice.features.journal.form

import androidx.lifecycle.SavedStateHandle
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.features.journal.english
import com.lattice.features.journal.saving.DRAFT_TEXT_CAP
import com.lattice.features.journal.saving.SaveMarker
import com.lattice.features.journal.timeline.composer.composerTextCut
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

/** A new entry's form across a background kill: nothing written is lost, and nothing is saved twice. */
class EntryFormRestoreTest : EntryFormTest() {
    private val nowMs = clock.now().toEpochMilliseconds()

    @Test fun everyPartComesBack() {
        val handle = SavedStateHandle()
        val coffee = trackerId("coffee")
        val sam = person("Sam")
        val first = form(handle = handle)
        first.ready()
        first.selectFace(Face.GOOD)
        first.selectEnergy(EnergyStep.HIGH)
        first.tapTracker(coffee)
        first.tapTracker(coffee)
        first.toggleWith(sam)
        first.setMode(sam, ContactMode.CALL)
        first.setText("half written")
        handle.awaitDraft { it?.contains("half written") == true }

        val s = form(handle = handle).until { it.board.isNotEmpty() && it.people.isNotEmpty() }
        assertEquals(Face.GOOD, s.face)
        assertEquals(EnergyStep.HIGH, s.energy)
        assertEquals(2, s.board.single { it.id == coffee }.count)
        assertEquals(PersonChip(sam, "Sam", selected = true, mode = ContactMode.CALL), s.people.single())
        assertEquals("half written", s.text)
        assertTrue(s.changed)
    }

    @Test fun peoplePickedAndUnmarkedStayOnTheChips() {
        val dana = listOf("Ari", "Bea", "Cora", "Dana").map(::person).last()
        val handle = SavedStateHandle()
        val first = form(handle = handle)
        await { first.setPeople(listOf(dana)) }
        first.toggleWith(dana)
        handle.awaitDraft { it?.contains("picked") == true && !it.contains("\"with\"") }
        val s = form(handle = handle).until { st -> st.people.any { it.id == dana } }
        assertFalse(s.people.single { it.id == dana }.selected)
    }

    @Test fun writeInsteadIsRemembered() {
        val handle = SavedStateHandle()
        val first = form(handle = handle)
        assertFalse(first.state.value.writing)
        first.writeInstead()
        assertTrue(first.until { it.writing }.writing)
        assertTrue(form(handle = handle).state.value.writing)
    }

    @Test fun anEmptyFormKeepsNoDraftAndASavedOneDropsIt() {
        val handle = SavedStateHandle()
        val vm = writing(handle)
        vm.ready()
        assertNull(handle.get<String>(FORM_DRAFT_KEY))
        vm.setText("about to save")
        handle.awaitDraft { it != null }
        assertTrue(vm.saveAndWait().saved)
        handle.awaitDraft { it == null }
    }

    /** Over the cap, escapes counted (60,000 newlines encode to over 120,000 characters), the last draft that fit stays. */
    @Test fun aTextOverTheCapKeepsTheLastDraftThatFit() {
        for (long in listOf("x".repeat(DRAFT_TEXT_CAP + 1), "\n".repeat(60_000))) {
            val handle = SavedStateHandle()
            val vm = writing(handle)
            vm.setText("fits")
            handle.awaitDraft { it?.contains("fits") == true }
            vm.setText(long)
            vm.until { it.text == long }
            assertEquals("fits", writing(handle).state.value.text)
        }
    }

    /** The longest text the field takes, then everything else on top: the draft still fits (CodeRabbit on #225). */
    @Test fun whatIsAddedToALongTextIsKeptToo() {
        val handle = SavedStateHandle()
        val sam = person("Sam")
        val first = writing(handle)
        first.setText("a".repeat(first.ready().textBudget))
        first.selectFace(Face.AWFUL)
        first.selectEnergy(EnergyStep.HIGH)
        first.state.value.board.forEach { first.setTrackerValue(it.id, 1234.5) }
        first.toggleWith(sam)
        first.setMode(sam, ContactMode.IN_PERSON)
        first.setOccurredAt(clock.now())
        handle.awaitDraft { it?.contains("occurredAtMs") == true }
        val s = writing(handle).until { it.people.isNotEmpty() && it.board.isNotEmpty() }
        assertTrue(s.people.single().selected && s.board.all { it.tapped })
    }

    // --- What the form was opened with is taken once ---

    /** The longest text the composer keeps, handed over: its draft is kept, so a kill in the form loses nothing. */
    @Test fun aHandOffAtTheComposersCapComesBackAfterAKill() {
        val text = "a".repeat(DRAFT_TEXT_CAP).let { it.take(composerTextCut(it)) }
        for (face in Face.entries) {
            val handle = SavedStateHandle()
            form(FormStart(text = text, face = face, writing = true), handle)
            handle.awaitDraft { it != null }
            assertEquals(text, writing(handle).state.value.text)
        }
    }

    @Test fun aRestoredDraftWinsOverWhatTheFormWasOpenedWith() {
        val sam = person("Sam")
        val handle = SavedStateHandle(mapOf(FORM_DRAFT_KEY to FormDraft(text = "kept").encode()))
        val s = form(FormStart(text = "handed", face = Face.GREAT, withPerson = sam), handle).until { it.people.isNotEmpty() }
        assertEquals("kept", s.text)
        assertNull(s.face)
        assertTrue(s.people.none { it.selected })
    }

    /** The owner cleared it all: after a kill the route still carries it, but it is not applied again. */
    @Test fun whatWasClearedDoesNotComeBack() {
        val sam = person("Sam")
        val start = FormStart(text = "tea", face = Face.GOOD, withPerson = sam)
        val handle = SavedStateHandle()
        val first = form(start, handle)
        handle.awaitDraft { it != null }
        first.setText("")
        first.selectFace(Face.GOOD)
        await { first.setPeople(emptyList()) }
        handle.awaitDraft { it == null }
        assertFalse(form(start, handle).until { it.people.isNotEmpty() }.hasContent)
    }

    // --- A save the kill interrupted ---

    /** What Android kept when it stopped the app in the middle of a save of [vm]: the draft from before it, and its marker. */
    private fun killedWhileSaving(handle: SavedStateHandle, vm: EntryFormViewModel, keepDraft: Boolean = true): SavedStateHandle {
        val draft = handle.awaitDraft { it != null }
        vm.saveAndWait()
        val marker = assertNotNull(handle.get<String>(FORM_SAVING_KEY))
        return SavedStateHandle(if (keepDraft) mapOf(FORM_DRAFT_KEY to draft, FORM_SAVING_KEY to marker) else mapOf(FORM_SAVING_KEY to marker))
    }

    private fun assertClosesAsSaved(stale: SavedStateHandle) {
        val s = form(handle = stale).until { it.saved }
        assertNull(s.moment, "no second save moment")
        assertEquals(entries().single().id, s.savedId)
        stale.awaitDraft { it == null }
    }

    @Test fun aSaveThatWentThroughClosesTheForm() {
        val handle = SavedStateHandle()
        val vm = form(FormStart(face = Face.GOOD), handle)
        vm.setText("before home")
        vm.setOccurredAt(clock.now() - 20.hours)
        handle.awaitDraft { it?.contains("before home") == true && it.contains("occurredAtMs") }
        assertClosesAsSaved(killedWhileSaving(handle, vm))
    }

    @Test fun aSaveThatWentThroughIsFoundWithoutADraft() {
        val handle = SavedStateHandle()
        val vm = writing(handle)
        vm.setText("saved then killed")
        assertClosesAsSaved(killedWhileSaving(handle, vm, keepDraft = false))
    }

    @Test fun aSaveTooLongToKeepIsFoundByItsMarker() {
        val handle = SavedStateHandle()
        val vm = writing(handle)
        vm.setText("fits")
        handle.awaitDraft { it?.contains("fits") == true }
        vm.setText("x".repeat(DRAFT_TEXT_CAP + 1))
        assertClosesAsSaved(killedWhileSaving(handle, vm))
    }

    /** Still unsaved as far as closing goes: a kill while the new-people prompt is up must not lead to a second entry. */
    @Test fun aSaveWaitingOnTheNewPeoplePromptIsFound() {
        val handle = SavedStateHandle()
        val vm = writing(handle)
        vm.setText("lunch with @nobody")
        assertClosesAsSaved(killedWhileSaving(handle, vm))
    }

    private fun interrupted(text: String) = SavedStateHandle(
        mapOf(
            FORM_DRAFT_KEY to FormDraft(face = "GOOD", text = text).encode(),
            FORM_SAVING_KEY to SaveMarker(nowMs, text.hashCode(), Face.GOOD.valence, null).encode(),
        ),
    )

    @Test fun aSaveThatNeverLandedGivesTheFormBack() {
        val stale = interrupted("before home")
        val vm = form(handle = stale)
        val s = vm.until { it.editable && it.canSave }
        assertEquals("before home", s.text)
        assertFalse(s.saved)
        // No race: the check removes the marker before the update that unlocks the form.
        assertNull(stale.get<String>(FORM_SAVING_KEY))
        vm.setText("edited")
        vm.until { it.text == "edited" }
    }

    /** While the save can't be checked the form is locked, a picked photo waits, and Save asks again instead of saving. */
    @Test fun aLookupThatFailsKeepsTheFormLockedAndSaveAsksAgain() {
        val stale = interrupted("before home")
        val marker = stale.get<String>(FORM_SAVING_KEY)
        // Only the lookup reads this column, so the rest of the form still works.
        await { db.useWriterConnection { it.execSQL("ALTER TABLE entries RENAME COLUMN created_at TO created_gone") } }
        val vm = form(handle = stale)
        val s = vm.until { it.error != null }
        assertEquals("Couldn't check whether your last save went through. Tap Save to check again.", s.error.english())
        assertFalse(s.editable)
        assertTrue(s.canSave, "Save can ask again")
        vm.setText("changed")
        vm.addPhotos(listOf(source(1)))
        vm.save()
        assertEquals("before home", vm.until { it.error != null && it.canSave }.text)
        assertEquals(marker, stale.get<String>(FORM_SAVING_KEY))

        await { db.useWriterConnection { it.execSQL("ALTER TABLE entries RENAME COLUMN created_gone TO created_at") } }
        vm.save()
        val done = vm.until { it.photos.size == 1 && !it.addingPhotos }
        assertTrue(done.editable)
        assertEquals("before home", done.text)
        assertTrue(entries().isEmpty(), "nothing was saved by asking")
    }
}
