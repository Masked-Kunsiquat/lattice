package com.lattice.features.people.page

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.repository.LINK_SUGGESTIONS
import com.lattice.core.data.repository.StayInTouchView
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class RelationshipsContentTest {
    private val jo = PersonLinkView(7, 2, "Jo", "mom", "child")

    @Test fun linkRowsShowOtherIsAndOpenPerson() = runComposeUiTest {
        val opened = mutableListOf<Long>()
        showPerson(state(categories = emptyList(), labels = listOf(FAMILY, WORK), links = listOf(jo)), openedPeople = opened)
        onNodeWithTag("header-labels").assertTextEquals("Family · Work")
        onNodeWithTag("header-link-7").assertTextEquals("Jo (mom) ›").performClick()
        onNodeWithTag("link-7").assertTextEquals("Jo (mom) ›").performClick()
        waitForIdle()
        assertEquals(listOf(2L, 2L), opened)
    }

    @Test fun addLinkOffersSuggestionsAndFreeText() = runComposeUiTest {
        val actions = RecordingActions()
        showPerson(
            state(categories = emptyList(), links = listOf(jo), others = listOf(summary(2, "Jo"), summary(3, "Alex"), summary(4, "Kim"))),
            actions,
        )
        onNodeWithTag("add-link").performClick()
        // Jo is already linked, so the picker offers only the others.
        onNodeWithTag("link-person-2").assertDoesNotExist()
        onNodeWithTag("link-person-3").performClick()
        LINK_SUGGESTIONS.forEach { (other, person) -> onNodeWithTag("link-suggestion-$other-$person").assertExists() }
        onNodeWithTag("link-suggestion-mom-child").performClick()
        onNodeWithTag("link-other-is").assertTextContains("mom")
        onNodeWithTag("link-person-is").assertTextContains("child")
        onNodeWithTag("link-save").performClick()
        waitForIdle()
        assertEquals(listOf("link(3,mom,child)"), actions.calls)

        // Free text works as well as the suggestions.
        onNodeWithTag("add-link").performClick()
        onNodeWithTag("link-person-4").performClick()
        onNodeWithTag("link-other-is").performTextReplacement("aunt")
        onNodeWithTag("link-person-is").performTextReplacement("niece")
        onNodeWithTag("link-save").performClick()
        waitForIdle()
        assertEquals(listOf("link(3,mom,child)", "link(4,aunt,niece)"), actions.calls)
    }

    @Test fun editAndUnlinkLink() = runComposeUiTest {
        val actions = RecordingActions()
        showPerson(state(categories = emptyList(), links = listOf(jo)), actions)
        onNodeWithTag("link-edit-7").performClick()
        onNodeWithTag("link-other-is").assertTextContains("mom")
        onNodeWithTag("link-person-is").assertTextContains("child")
        onNodeWithTag("link-other-is").performTextReplacement("stepmom")
        onNodeWithTag("link-save").performClick()
        waitForIdle()
        assertEquals(listOf("editLink(7,stepmom,child)"), actions.calls)

        onNodeWithTag("link-unlink-7").performClick()
        onNodeWithText("Unlink Jo?").assertExists()
        onNodeWithTag("confirm-cancel").performClick()
        waitForIdle()
        assertEquals(1, actions.calls.size)
        onNodeWithTag("link-unlink-7").performClick()
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals("unlink(7)", actions.calls.last())
    }

    @Test fun addLabelIsMultiSelectWithManage() = runComposeUiTest {
        val actions = RecordingActions()
        val managed = mutableListOf<String>()
        showPerson(state(categories = emptyList(), labels = listOf(FAMILY)), actions, managed = managed)
        onNodeWithTag("add-label").performClick()
        onNodeWithTag("label-chip-1").assertIsSelected()
        onNodeWithTag("label-chip-3").performClick()
        onNodeWithTag("labels-save").performClick()
        waitForIdle()
        assertEquals(listOf("setLabels([1, 3])"), actions.calls)

        onNodeWithTag("add-label").performClick()
        onNodeWithText("Manage labels").performClick()
        waitForIdle()
        assertEquals(listOf("labels"), managed)
    }

    @Test fun stayInTouchOffAndEveryN() = runComposeUiTest {
        val actions = RecordingActions()
        showPerson(
            state(categories = emptyList(), stayInTouch = StayInTouchView(3, LocalDate(2026, 11, 28), LocalDate(2026, 12, 19), false)),
            actions,
        )
        onNodeWithTag("section-stay-in-touch").assertTextEquals("Stay in touch: every 3 weeks · last with Nov 28").performClick()
        onNodeWithTag("touch-every").assertIsSelected()
        onNodeWithTag("touch-weeks").assertTextContains("3")

        // Out of range: the dialog says so and nothing is saved.
        onNodeWithTag("touch-weeks").performTextReplacement("60")
        onNodeWithTag("touch-save").performClick()
        onNodeWithText("Choose between 1 and 52 weeks.").assertExists()
        assertTrue(actions.calls.isEmpty(), "calls ${actions.calls}")

        // Off turns it off whatever the weeks field says.
        onNodeWithTag("touch-off").performClick()
        onNodeWithTag("touch-save").performClick()
        waitForIdle()
        assertEquals(listOf("setStayInTouch(null)"), actions.calls)

        onNodeWithTag("section-stay-in-touch").performClick()
        onNodeWithTag("touch-every").performClick()
        onNodeWithTag("touch-weeks").performTextReplacement("2")
        onNodeWithTag("touch-save").performClick()
        waitForIdle()
        assertEquals(listOf("setStayInTouch(null)", "setStayInTouch(2)"), actions.calls)
    }

    @Test fun stayInTouchOffRowReadsOff() = runComposeUiTest {
        showPerson(state(categories = emptyList()))
        onNodeWithTag("section-stay-in-touch").assertTextEquals("Stay in touch: off").performClick()
        onNodeWithTag("touch-off").assertIsSelected()
    }

    @Test fun manageCategoriesOpensCategories() = runComposeUiTest {
        val managed = mutableListOf<String>()
        showPerson(state(), managed = managed)
        onNodeWithTag("manage-categories").performClick()
        waitForIdle()
        assertEquals(listOf("categories"), managed)
    }
}
