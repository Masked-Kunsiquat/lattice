package com.lattice.features.journal.form

import com.lattice.core.data.mood.Face
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import com.lattice.features.journal.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first

/** "Add people?" after a save whose text has handles that belong to no one yet, whichever way the form was opened. */
class EntryFormPeoplePromptTest : EntryFormTest() {
    /** A form just saved with [text], its prompt up. */
    private fun asked(text: String): EntryFormViewModel = writing().also {
        it.setText(text)
        val s = it.saveAndWait()
        assertTrue(s.peoplePrompt.pending.isNotEmpty())
        assertFalse(s.saved)
        assertEquals(1, entries().size)
    }

    @Test fun addingThePersonFinishesTheSave() {
        for ((handle, start) in listOf("jo" to FormStart(writing = true), "al" to FormStart(face = Face.GOOD))) {
            val vm = form(start)
            vm.setText("met @$handle")
            assertEquals(setOf(handle), vm.saveAndWait().peoplePrompt.pending)
            vm.addPerson(handle, "New $handle")
            val s = vm.until { it.saved }
            assertNotNull(s.moment, "the moment waited for the prompt")
            assertEquals(listOf("New $handle"), item(s.savedId!!).mentioned.map { it.displayName })
        }
    }

    /** While the prompt is up the entry is saved: nothing can change it, and Save can't add a second one. */
    @Test fun theFormIsDoneWhileThePromptIsUp() {
        val vm = asked("met @jo")
        assertFalse(vm.state.value.editable || vm.state.value.canSave)
        vm.setText("other")
        vm.save()
        vm.skipPerson("jo")
        assertEquals("met @jo", vm.until { it.saved }.text)
        assertEquals(1, entries().size)
        assertEquals(0, await { people.people().first().size })
    }

    @Test fun aRefusalShowsOnItsOwnRow() {
        val vm = asked("met @kim and @lee")
        person("Kim")
        vm.addPerson("kim", "Kim again")
        val s = vm.until { it.peoplePrompt.errors.isNotEmpty() }
        assertEquals("Handle @kim is already taken", s.peoplePrompt.errors.getValue("kim").english())
        assertEquals(setOf("kim", "lee"), s.peoplePrompt.pending)
        vm.addPerson("lee", "Lee")
        assertEquals(setOf("kim"), vm.until { "lee" !in it.peoplePrompt.pending }.peoplePrompt.errors.keys)
    }

    /** #110 review: a refused name still reads as the refusal, not "Please try again", even when it comes back wrapped. */
    @Test fun aRefusedNameSaysWhy() {
        val vm = asked("met @kim")
        vm.addPerson("kim", "  ")
        assertEquals("Name is blank", vm.until { it.peoplePrompt.errors.isNotEmpty() }.peoplePrompt.errors.getValue("kim").english())
        vm.createPerson = { _, _ -> DataResult.Error(AppError.DatabaseError.QueryError(AppError.ValidationError.Refused(InputProblem.HANDLE_BLANK))) }
        vm.addPerson("kim", "Kim")
        vm.until { it.peoplePrompt.errors["kim"]?.english() == "Handle is blank" }
    }

    @Test fun aDoubleTapCreatesOnePersonAndTheRestWaitsForIt() {
        val vm = asked("met @jo and @al")
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        vm.createPerson = { name, handle ->
            calls++
            gate.await()
            people.create(name, handle)
        }
        vm.addPerson("jo", "Jo")
        vm.addPerson("jo", "Jo")
        vm.dismissPending()
        vm.skipPerson("jo")
        assertEquals(setOf("jo", "al"), vm.until { it.peoplePrompt.adding == setOf("jo") }.peoplePrompt.pending)
        gate.complete(Unit)
        assertEquals(setOf("al"), vm.until { "jo" !in it.peoplePrompt.pending }.peoplePrompt.pending)
        vm.dismissPending()
        vm.until { it.saved }
        assertEquals(1, calls)
    }

    @Test fun aCrashWhileAddingCanBeDismissed() {
        val vm = asked("met @jo")
        vm.createPerson = { _, _ -> throw IllegalStateException("boom") }
        vm.addPerson("jo", "Jo")
        assertTrue(vm.until { it.peoplePrompt.errors.isNotEmpty() }.peoplePrompt.adding.isEmpty())
        vm.dismissPending()
        vm.until { it.saved }
    }

    @Test fun dismissingWithNothingAskedDoesNothing() {
        val vm = writing()
        vm.dismissPending()
        assertFalse(vm.ready().saved)
    }
}
