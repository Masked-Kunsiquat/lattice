package com.lattice.features.journal.entry.read

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ai.GIFT_IDEA
import com.lattice.core.ai.GroundedSuggestion
import com.lattice.core.data.model.PersonRef
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class SuggestionCardTest {
    private val figs = GroundedSuggestion(0, "loves figs", "Likes")
    private val chess = GroundedSuggestion(1, "plays chess", "Likes")
    private val scarf = GroundedSuggestion(2, "a red scarf", "Notes")
    private val ready = SuggestionCardState.Ready(
        listOf(
            PersonSuggestions(PersonRef(7, "Sam"), listOf(figs, chess)),
            PersonSuggestions(PersonRef(8, "Zoe"), listOf(scarf)),
        ),
    )

    private val notes = SaveTarget.Category(1, "Notes")
    private val likes = SaveTarget.Category(2, "Likes")
    private val targets = listOf(notes, likes, SaveTarget.GiftIdea)

    private class Recorded {
        val saves = mutableListOf<List<Any>>()
        val dismissed = mutableListOf<Pair<Long, GroundedSuggestion>>()
        var cardDismissed = 0
        var retries = 0
    }

    private fun ComposeUiTest.show(state: SuggestionCardState): Recorded {
        val r = Recorded()
        val actions = SuggestionCardActions(
            onSave = { p, s, t, target -> r.saves += listOf(p, s, t, target) },
            onDismiss = { p, s -> r.dismissed += p to s },
            onDismissCard = { r.cardDismissed++ },
            onTryAgain = { r.retries++ },
        )
        setContent {
            LatticeTheme {
                Box { SuggestionCard(state, targets, actions) }
            }
        }
        return r
    }

    private fun tag(person: Long, s: GroundedSuggestion) = "suggestion-$person-${s.sentenceIndex}-${s.text}"

    @Test fun cardRowsSaveEditDismiss() = runComposeUiTest {
        val r = show(ready)
        onNodeWithText("Details for Sam?").assertExists()
        onNodeWithText("Details for Zoe?").assertExists()
        onNodeWithText("loves figs").assertExists()
        assertEquals(0, onAllNodesWithText("×", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size, "×") // icons now (#123)
        onNodeWithContentDescription("Dismiss suggestions").assertExists()

        // Save as suggested.
        onNodeWithTag("${tag(7, figs)}-save").performClick()
        waitForIdle()
        assertEquals(listOf<Any>(7L, figs, "loves figs", likes), r.saves.last())

        // Edit inline, then Save.
        onNodeWithTag("${tag(7, chess)}-edit").performClick()
        waitForIdle()
        onNodeWithTag("${tag(7, chess)}-field").performTextReplacement("chess")
        onNodeWithTag("${tag(7, chess)}-save").performClick()
        waitForIdle()
        assertEquals(listOf<Any>(7L, chess, "chess", likes), r.saves.last())

        // Change the category to Gift idea, then Save.
        onNodeWithTag("${tag(8, scarf)}-category").performClick()
        waitForIdle()
        onNodeWithText(GIFT_IDEA).performClick()
        waitForIdle()
        onNodeWithTag("${tag(8, scarf)}-save").performClick()
        waitForIdle()
        assertEquals(listOf<Any>(8L, scarf, "a red scarf", SaveTarget.GiftIdea), r.saves.last())

        // × on a row, and × on the card.
        onNodeWithTag("${tag(8, scarf)}-dismiss").performClick()
        waitForIdle()
        assertEquals(listOf(8L to scarf), r.dismissed)
        onNodeWithTag("suggestion-card-dismiss").performClick()
        waitForIdle()
        assertEquals(1, r.cardDismissed)
    }

    @Test fun failedCardShowsTryAgain() = runComposeUiTest {
        val message = "This entry is too long for suggestions."
        val r = show(SuggestionCardState.Failed(UiText.Raw(message)))
        onNodeWithText(message).assertExists()
        onNodeWithText("Try again").performClick()
        waitForIdle()
        assertEquals(1, r.retries)
    }

    @Test fun hiddenShowsNothingAndLoadingShowsProgress() = runComposeUiTest {
        var state by mutableStateOf<SuggestionCardState>(SuggestionCardState.Hidden)
        val actions = SuggestionCardActions({ _, _, _, _ -> }, { _, _ -> }, {}, {})
        setContent { LatticeTheme { SuggestionCard(state, emptyList(), actions) } }
        onNodeWithTag("suggestion-card").assertDoesNotExist()
        state = SuggestionCardState.Loading
        waitForIdle()
        onNodeWithText("Finding details…").assertExists()
    }

    @Test fun aUserCategoryNamedGiftIdeaSavesAsThatCategory() = runComposeUiTest {
        val giftCategory = SaveTarget.Category(5, GIFT_IDEA)
        val r = Recorded()
        val actions = SuggestionCardActions({ p, s, t, target -> r.saves += listOf(p, s, t, target) }, { _, _ -> }, {}, {})
        val row = GroundedSuggestion(0, "a red scarf", "Notes")
        val state = SuggestionCardState.Ready(listOf(PersonSuggestions(PersonRef(7, "Sam"), listOf(row))))
        setContent { LatticeTheme { Box { SuggestionCard(state, listOf(notes, giftCategory, SaveTarget.GiftIdea), actions) } } }
        onNodeWithTag("${tag(7, row)}-category").performClick()
        waitForIdle()
        // The menu lists both "Gift idea" choices: the first is the user's category.
        onAllNodesWithText(GIFT_IDEA)[0].performClick()
        waitForIdle()
        onNodeWithTag("${tag(7, row)}-save").performClick()
        waitForIdle()
        assertEquals(listOf<Any>(7L, row, "a red scarf", giftCategory), r.saves.last())
    }

    @Test fun aRestoredRowKeepsItsChosenTarget() = runComposeUiTest {
        val row = GroundedSuggestion(0, "figs", "Likes")
        val state = SuggestionCardState.Ready(
            listOf(PersonSuggestions(PersonRef(7, "Sam"), listOf(row))),
            chosen = mapOf((7L to row) to SaveTarget.GiftIdea),
        )
        val r = show(state)
        onNodeWithTag("${tag(7, row)}-save").performClick()
        waitForIdle()
        assertEquals(listOf<Any>(7L, row, "figs", SaveTarget.GiftIdea), r.saves.last())
    }

    @Test fun aRowDraftSurvivesRecreation() = runComposeUiTest {
        val r = Recorded()
        val actions = SuggestionCardActions({ p, s, t, target -> r.saves += listOf(p, s, t, target) }, { _, _ -> }, {}, {})
        // Recreation by hand (StateRestorationTester is not implemented on the JVM): save the
        // registry, drop the content, and compose it again from what was saved.
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })
        var shown by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                if (shown) LatticeTheme { Box { SuggestionCard(ready, targets, actions) } }
            }
        }
        onNodeWithTag("${tag(7, chess)}-edit").performClick()
        waitForIdle()
        onNodeWithTag("${tag(7, chess)}-field").performTextReplacement("chess")
        onNodeWithTag("${tag(7, chess)}-category").performClick()
        waitForIdle()
        onNodeWithText(GIFT_IDEA).performClick()
        waitForIdle()

        val saved = runOnIdle { registry.performSave() }
        runOnIdle { shown = false }
        waitForIdle()
        runOnIdle {
            registry = SaveableStateRegistry(saved) { true }
            shown = true
        }
        waitForIdle()

        // Still editing, with the edited text and the chosen target.
        onNodeWithTag("${tag(7, chess)}-field").assertTextContains("chess")
        onNodeWithTag("${tag(7, chess)}-save").performClick()
        waitForIdle()
        assertEquals(listOf<Any>(7L, chess, "chess", SaveTarget.GiftIdea), r.saves.last())
    }
}
