package com.lattice.core.ui.components

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextRange
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The `@` suggestions search and the composer share (#129). */
@OptIn(ExperimentalTestApi::class)
class PersonSuggestionsTest {
    private fun person(id: Long, name: String, handle: String, archived: Boolean = false) =
        PersonSummary(id, name, handle, lastWith = null, archived = archived)

    private fun box(text: String, cursor: Int) = TextFieldState(text, TextRange(cursor))

    @Test fun atWordIsTheWordAtTheCursor() {
        assertEquals(AtWord(3, 6, "no"), atWord(box("hi @no", 6)))
        assertNull(atWord(box("hi @", 4)))
        assertNull(atWord(box("a@b", 3)))
        assertEquals(AtWord(0, 5, "noor"), atWord(box("@noor x", 1)))
    }

    @Test fun aPickAddsASpaceOnlyWhereNoneFollows() {
        assertEquals("@noor ", atPickText("hi @no", AtWord(3, 6, "no"), "noor"))
        assertEquals("@noor", atPickText("hi @no there", AtWord(3, 6, "no"), "noor"))
        assertEquals("@noor", atPickText("@no\nnext", AtWord(0, 3, "no"), "noor"))
    }

    @Test fun peopleMatchHandleOrAWordOfTheName() {
        val people = listOf(person(1, "Mira Calder", "mira"), person(2, "Mike Ross", "mike"), person(3, "Sam Ito", "sam"))
        assertEquals(listOf("Mira Calder", "Mike Ross"), peopleMatching(people, "mi").map { it.displayName })
        assertEquals(listOf("Sam Ito"), peopleMatching(people, "ito").map { it.displayName })
        assertEquals(emptyList(), peopleMatching(people, ""))
    }

    @Test fun livePeopleComeFirst() {
        val people = listOf(person(1, "Mia Park", "mia", archived = true), person(2, "Mira Calder", "mira"))
        assertEquals(listOf("Mira Calder", "Mia Park"), peopleMatching(people, "mi").map { it.displayName })
    }

    @Test fun atMostFive() {
        val people = (1..7).map { person(it.toLong(), "Mira $it", "mira$it") }
        assertEquals(5, peopleMatching(people, "mira").size)
    }

    @Test fun aPickedRowCallsBack() = runComposeUiTest {
        val mira = person(1, "Mira Calder", "mira")
        var picked: PersonSummary? = null
        setContent { LatticeTheme { PersonSuggestionRows(listOf(mira), onPick = { picked = it }) } }
        onNodeWithText("Mira Calder  @mira").performClick()
        assertEquals(mira, picked)
    }
}
