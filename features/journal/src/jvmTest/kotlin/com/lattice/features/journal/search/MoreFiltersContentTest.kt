package com.lattice.features.journal.search

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.TrackerCondition
import com.lattice.core.data.search.TrackerTest
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.journal.composed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class MoreFiltersContentTest {
    private val sam = PersonSummary(1, "Sam Ito", "sam", null)
    private val sleep =
        TrackerEntity(id = 1, tag = "sleep", label = "Sleep", emoji = "😴", kind = TrackerKind.VALUE, unit = "h", onBoard = true, boardOrder = 0)
    private val coffee = TrackerEntity(id = 2, tag = "coffee", label = "Coffee", emoji = "☕", kind = TrackerKind.TOGGLE, onBoard = true, boardOrder = 1)
    private val today = LocalDate(2026, 12, 10)

    private var draft = SearchFilter()
    private var shown = mutableListOf<SearchFilter>()
    private var cleared = 0

    private fun androidx.compose.ui.test.ComposeUiTest.show(state: MoreFiltersUiState) {
        draft = state.draft
        setContent {
            LatticeTheme {
                MoreFiltersContent(
                    state = state,
                    today = today,
                    onBack = {},
                    onEdit = { draft = it(draft) },
                    onClear = { cleared++ },
                    onShow = { shown += it },
                )
            }
        }
    }

    @Test fun buttonCopy() {
        assertEquals("Done", composed { showLabel(SearchFilter(), null) })
        assertEquals("Show entries", composed { showLabel(SearchFilter(kind = EntryKind.ENTRY), null) })
        assertEquals("No entries match", composed { showLabel(SearchFilter(kind = EntryKind.ENTRY), 0) })
        assertEquals("Show 1 entry", composed { showLabel(SearchFilter(kind = EntryKind.ENTRY), 1) })
        assertEquals("Show 12 entries", composed { showLabel(SearchFilter(kind = EntryKind.ENTRY), 12) })
    }

    @Test fun customRanges() {
        val dec1 = 1764547200000L // 2025-12-01T00:00Z
        val dec5 = dec1 + 4 * 86_400_000L
        val one = LocalDate(2025, 12, 1)
        val five = LocalDate(2025, 12, 5)
        assertEquals(com.lattice.core.data.search.DateRange(one, five), customRange(dec1, dec5))
        assertEquals(com.lattice.core.data.search.DateRange(one, five), customRange(dec5, dec1))
        assertEquals(com.lattice.core.data.search.DateRange(one, one), customRange(dec1, null))
        assertEquals(com.lattice.core.data.search.DateRange(five, five), customRange(null, dec5))
        assertEquals(null, customRange(null, null))
    }

    @Test fun noMatchesDisablesTheButton() = runComposeUiTest {
        show(MoreFiltersUiState(draft = SearchFilter(kind = EntryKind.ENTRY), count = 0))
        onNodeWithText("No entries match").assertIsNotEnabled()
    }

    @Test fun showHandsTheDraftBack() = runComposeUiTest {
        val f = SearchFilter(text = "walk", kind = EntryKind.ENTRY)
        show(MoreFiltersUiState(draft = f, count = 3))
        onNodeWithText("Show 3 entries").assertIsEnabled().performClick()
        assertEquals(listOf(f), shown)
    }

    @Test fun tappingAPersonAddsThemAndTheToggleSetsHow() = runComposeUiTest {
        show(MoreFiltersUiState(people = listOf(sam)))
        onNodeWithText("Sam Ito").performScrollTo().performClick()
        assertEquals(listOf(PersonFilter(1, PersonFilter.How.EITHER)), draft.people)
    }

    @Test fun theHowToggle() = runComposeUiTest {
        show(MoreFiltersUiState(draft = SearchFilter(people = listOf(PersonFilter(1, PersonFilter.How.EITHER))), people = listOf(sam)))
        onNodeWithTag("how-1-WITH").performScrollTo().performClick()
        assertEquals(listOf(PersonFilter(1, PersonFilter.How.WITH)), draft.people)
    }

    @Test fun aPlaceChipToggles() = runComposeUiTest {
        show(MoreFiltersUiState(places = listOf("park", "home")))
        onNodeWithText("~park").performScrollTo().performClick()
        assertEquals(setOf("park"), draft.places)
    }

    @Test fun clearCallsClear() = runComposeUiTest {
        show(MoreFiltersUiState(draft = SearchFilter(kind = EntryKind.ENTRY)))
        onNodeWithText("Clear").performClick()
        assertEquals(1, cleared)
    }

    @Test fun aTrackerConditionShowsWithItsX() = runComposeUiTest {
        show(MoreFiltersUiState(draft = SearchFilter(trackers = listOf(TrackerCondition(2, TrackerTest.Had))), trackers = listOf(sleep, coffee)))
        assertEquals(0, onAllNodesWithText("×", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size, "×") // an icon now (#123)
        onNodeWithText("Add tracker").assertExists()
        // Read as "Remove …" like the search chips, now that the × is a silent icon.
        onNode(hasText("☕ Coffee", substring = true)).assert(
            SemanticsMatcher("click label starts Remove") {
                it.config.getOrNull(SemanticsActions.OnClick)?.label?.startsWith("Remove ☕ Coffee") ==
                    true
            },
        )
        onNodeWithText("☕ Coffee", substring = true).performScrollTo().performClick()
        assertEquals(emptyList(), draft.trackers)
    }

    @Test fun aToggleTrackerOffersHadOrNot() = runComposeUiTest {
        var added: TrackerCondition? = null
        setContent { LatticeTheme { TrackerConditionDialog(listOf(sleep, coffee), onAdd = { added = it }, onDismiss = {}) } }
        onNodeWithText("☕ Coffee").performClick()
        onNodeWithText("Didn't have it").performClick()
        onNodeWithText("Add").performClick()
        assertEquals(TrackerCondition(2, TrackerTest.DidNotHave), added)
    }

    @Test fun aValueTrackerNeedsANumber() = runComposeUiTest {
        var added: TrackerCondition? = null
        setContent { LatticeTheme { TrackerConditionDialog(listOf(sleep, coffee), onAdd = { added = it }, onDismiss = {}) } }
        onNodeWithText("😴 Sleep").performClick()
        onNodeWithText("Under").performClick()
        onNodeWithText("Add").assertIsNotEnabled()
        onNodeWithTag("tracker-amount").performTextInput("6,5")
        onNodeWithText("Add").assertIsEnabled().performClick()
        assertEquals(TrackerCondition(1, TrackerTest.Below(6.5)), added)
    }

    @Test fun aPlaceOrContextNoLongerInUseStillShowsAndCanBeRemoved() = runComposeUiTest {
        show(MoreFiltersUiState(draft = SearchFilter(places = setOf("cafe"), contexts = setOf("gym")), places = listOf("park")))
        onNodeWithText("+gym").performScrollTo().assertExists()
        onNodeWithText("~cafe").performScrollTo().performClick()
        assertEquals(emptySet(), draft.places)
    }

    @Test fun aFailedCountSaysSoAndStillShows() = runComposeUiTest {
        val f = SearchFilter(kind = EntryKind.ENTRY)
        show(MoreFiltersUiState(draft = f, countFailed = true))
        onNodeWithText("Couldn't count. Show entries").assertIsEnabled().performClick()
        assertEquals(listOf(f), shown)
    }

    @Test fun talkBackLabels() = runComposeUiTest {
        show(MoreFiltersUiState(draft = SearchFilter(people = listOf(PersonFilter(1, PersonFilter.How.EITHER))), people = listOf(sam)))
        onNodeWithContentDescription("From mood: Good").assertExists()
        onNodeWithContentDescription("To mood: Good").assertExists()
        onNodeWithTag("how-1-WITH").assert(hasContentDescription("Sam Ito: with"))
    }

    @Test fun theTrackerDialogReadsWell() = runComposeUiTest {
        setContent { LatticeTheme { TrackerConditionDialog(listOf(sleep, coffee), onAdd = {}, onDismiss = {}) } }
        onNodeWithText("☕ Coffee").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        onNodeWithText("😴 Sleep").performClick()
        onNodeWithTag("tracker-amount").assert(hasText("Amount"))
    }
}
