package com.lattice.features.people.page

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.repository.LINK_SUGGESTIONS
import com.lattice.core.data.repository.StayInTouchView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class RelationshipsContentTest {
    private val jo = PersonLinkView(7, 2, "Jo", "mom", "child")

    /**
     * Labels and links are chips under the name; a link chip's menu opens the other person (#129).
     * Jo is Sam's mom, so Sam's page reads "Jo's child": the possessive takes what Sam is to Jo.
     */
    @Test fun linkChipsShowWhatThisPersonIsAndOpenTheOther() = runComposeUiTest {
        val opened = mutableListOf<Long>()
        showPerson(state(categories = emptyList(), labels = listOf(FAMILY, WORK), links = listOf(jo)), openedPeople = opened)
        onNodeWithTag("person-label-1").assertTextEquals("Family")
            .assert(SemanticsMatcher("taps edit labels") { it.config[SemanticsActions.OnClick].label == "Edit labels" })
        onNodeWithTag("person-label-3").assertTextEquals("Work")
        onNodeWithTag("add-label").assertDoesNotExist()
        onNodeWithTag("person-link-7").assertTextEquals("Jo's child").performClick()
        onNodeWithTag("link-open-7").assertTextEquals("Open Jo").performClick()
        waitForIdle()
        assertEquals(listOf(2L), opened)
    }

    @Test fun aPersonWithNoLabelsAddsOneFromTheChip() = runComposeUiTest {
        val actions = RecordingActions()
        showPerson(state(categories = emptyList()), actions)
        onNodeWithTag("add-label").performClick()
        onNodeWithTag("label-chip-2").performClick()
        onNodeWithTag("labels-save").performClick()
        waitForIdle()
        assertEquals(listOf("setLabels([2])"), actions.calls)
    }

    @Test fun addLinkOffersSuggestionsAndFreeText() = runComposeUiTest {
        val actions = RecordingActions()
        showPerson(
            state(categories = emptyList(), links = listOf(jo), others = listOf(summary(2, "Jo"), summary(3, "Alex"), summary(4, "Kim"))),
            actions,
        )
        openMenu("menu-add-link")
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
        openMenu("menu-add-link")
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
        onNodeWithTag("person-link-7").performClick()
        onNodeWithTag("link-edit-7").performClick()
        onNodeWithTag("link-other-is").assertTextContains("mom")
        onNodeWithTag("link-person-is").assertTextContains("child")
        onNodeWithTag("link-other-is").performTextReplacement("stepmom")
        onNodeWithTag("link-save").performClick()
        waitForIdle()
        assertEquals(listOf("editLink(7,stepmom,child)"), actions.calls)

        onNodeWithTag("person-link-7").performClick()
        onNodeWithTag("link-unlink-7").performClick()
        onNodeWithText("Unlink Jo?").assertExists()
        onNodeWithTag("confirm-cancel").performClick()
        waitForIdle()
        assertEquals(1, actions.calls.size)
        onNodeWithTag("person-link-7").performClick()
        onNodeWithTag("link-unlink-7").performClick()
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals("unlink(7)", actions.calls.last())
    }

    @Test fun addLabelIsMultiSelectWithManage() = runComposeUiTest {
        val actions = RecordingActions()
        val managed = mutableListOf<String>()
        showPerson(state(categories = emptyList(), labels = listOf(FAMILY)), actions, managed = managed)
        onNodeWithTag("person-label-1").performClick()
        onNodeWithTag("label-chip-1").assertIsSelected()
        onNodeWithTag("label-chip-3").performClick()
        onNodeWithTag("labels-save").performClick()
        waitForIdle()
        assertEquals(listOf("setLabels([1, 3])"), actions.calls)

        onNodeWithTag("person-label-1").performClick()
        onNodeWithText("Manage labels").performClick()
        waitForIdle()
        assertEquals(listOf("labels"), managed)
    }

    /** The ⋮ menu reaches what the page no longer shows as rows. */
    private fun ComposeUiTest.openMenu(item: String) {
        onNodeWithContentDescription("More").performClick()
        onNodeWithTag(item).performClick()
    }

    @Test fun stayInTouchOffAndEveryN() = runComposeUiTest {
        val actions = RecordingActions()
        showPerson(
            state(categories = emptyList(), stayInTouch = StayInTouchView(3, LocalDate(2026, 11, 28), LocalDate(2026, 12, 19), false)),
            actions,
        )
        onNodeWithTag("section-stay-in-touch").assertTextEquals("Stay in touch: every 3 weeks · next by Dec 19").performClick()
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

    /** Off, there is no card: the menu holds "Stay in touch…" (#129). */
    @Test fun stayInTouchOffShowsNoCardAndOpensFromTheMenu() = runComposeUiTest {
        showPerson(state(categories = emptyList()))
        onNodeWithTag("section-stay-in-touch").assertDoesNotExist()
        openMenu("menu-stay-in-touch")
        onNodeWithTag("touch-off").assertIsSelected()
    }

    @Test fun theMenuOffersStayInTouchOnlyWhileItIsOff() = runComposeUiTest {
        showPerson(state(categories = emptyList(), stayInTouch = StayInTouchView(3, null, LocalDate(2026, 12, 19), false)))
        onNodeWithContentDescription("More").performClick()
        onNodeWithTag("menu-add-link").assertExists()
        onNodeWithTag("menu-stay-in-touch").assertDoesNotExist()
    }

    @Test fun manageCategoriesOpensCategories() = runComposeUiTest {
        val managed = mutableListOf<String>()
        showPerson(state(), managed = managed)
        onNodeWithTag("about-add").performClick()
        onNodeWithTag("about-manage-categories").performClick()
        waitForIdle()
        assertEquals(listOf("categories"), managed)
    }
}
