package com.lattice.features.journal.search

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.search.Highlighted
import com.lattice.core.data.search.MeaningProgress
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json

@OptIn(ExperimentalTestApi::class)
class SearchContentTest {
    private val sam = PersonSummary(1, "Sam Ito", "sam", null)
    private val mira = PersonSummary(2, "Mira Calder", "mira", null)
    private val item = TimelineItem(
        id = 7,
        occurredAt = Instant.parse("2026-12-03T09:30:00Z"),
        localDate = LocalDate(2026, 12, 3),
        mood = null,
        text = "Walked the dog",
        trackers = emptyList(),
        withPeople = emptyList(),
        mentioned = emptyList(),
    )

    private var filters = mutableListOf<SearchFilter>()
    private var opened = mutableListOf<Long>()
    private var calls = mutableListOf<String>()
    private var loadMores = 0
    private var moreFilters = 0
    private var retries = 0

    private fun androidx.compose.ui.test.ComposeUiTest.show(state: SearchUiState, text: TextFieldState = TextFieldState()) {
        setContent { LatticeTheme { Content(state, text) } }
    }

    @Composable
    private fun Content(state: SearchUiState, text: TextFieldState = remember { TextFieldState() }) {
        SearchContent(
            state = state,
            textState = text,
            today = LocalDate(2026, 12, 10),
            onBack = {},
            onOpen = { opened += it },
            onText = { calls += "text:$it" },
            onFilter = {
                filters += it
                calls += "filter"
            },
            onLoadMore = { loadMores++ },
            onMoreFilters = { moreFilters++ },
            onRetry = { retries++ },
            suggestPeople = { p -> listOf(sam, mira).filter { it.handle.startsWith(p) } },
            photo = { _, _, _ -> },
        )
    }

    @Test fun idleShowsThePrompt() = runComposeUiTest {
        show(SearchUiState())
        onNodeWithText("Search your journal").assertExists()
    }

    @Test fun noMatchesSaysWhatWasLookedFor() = runComposeUiTest {
        var filter by mutableStateOf(SearchFilter(text = "kayak"))
        setContent { LatticeTheme { Content(SearchUiState(filter = filter, phase = SearchUiState.Phase.DONE, endReached = true)) } }
        onNodeWithText("No entries have this word").assertExists()
        onNodeWithText("Related entries").assertDoesNotExist()
        filter = SearchFilter(text = "kayak ?")
        onNodeWithText("No entries have this word").assertExists()
        filter = SearchFilter(text = "kayak trip")
        onNodeWithText("No entries have all these words").assertExists()
        filter = filter.copy(people = listOf(PersonFilter(1, PersonFilter.How.EITHER)))
        onNodeWithText("No entries match").assertExists()
    }

    /** Related entries (#73) are a list of their own, and open like the others. */
    @Test fun relatedEntriesFollowUnderTheirOwnHeading() = runComposeUiTest {
        val close = SearchResult(item.copy(id = 9, text = "Nothing left in me"), Highlighted("Nothing left in me", emptyList()))
        show(SearchUiState(filter = SearchFilter(text = "burned out"), phase = SearchUiState.Phase.DONE, endReached = true, related = listOf(close)))
        onNodeWithText("No entries have all these words").assertExists()
        onNodeWithText("Related entries").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        onNodeWithText("Close in meaning, so some may not fit.").assertExists()
        onNodeWithText("Nothing left in me", useUnmergedTree = true).performClick()
        assertEquals(listOf(9L), opened)
    }

    @Test fun olderEntriesStillBeingReadAreCounted() = runComposeUiTest {
        show(
            SearchUiState(
                filter = SearchFilter(text = "burned out"),
                phase = SearchUiState.Phase.DONE,
                endReached = true,
                gettingReady = MeaningProgress(540, 1420),
            ),
        )
        onNodeWithText("Getting your older entries ready: 540 of 1420. You can keep using Lattice.").assertExists()
    }

    @Test fun aResultOpensItsEntry() = runComposeUiTest {
        show(
            SearchUiState(
                filter = SearchFilter(text = "dog"),
                phase = SearchUiState.Phase.DONE,
                endReached = true,
                results = listOf(SearchResult(item, Highlighted("Walked the dog", listOf(11..13)))),
            ),
        )
        onNodeWithText("Walked the dog", useUnmergedTree = true).performClick()
        assertEquals(listOf(7L), opened)
    }

    @Test fun aChipsXRemovesItsFilter() = runComposeUiTest {
        val f = SearchFilter(text = "walk", people = listOf(PersonFilter(1, PersonFilter.How.EITHER)))
        show(SearchUiState(filter = f, phase = SearchUiState.Phase.DONE, people = listOf(sam, mira)))
        onNodeWithText("Sam Ito", substring = true).performClick()
        assertEquals(listOf(f.copy(people = emptyList())), filters)
    }

    @Test fun atNameOffersPeopleAndPickingMakesAChip() = runComposeUiTest {
        val text = TextFieldState("lunch @mi")
        show(SearchUiState(people = listOf(sam, mira)), text)
        onNodeWithText("Mira Calder", substring = true).performClick()
        waitForIdle()
        assertEquals("lunch ", text.text.toString())
        assertEquals(listOf(PersonFilter(2, PersonFilter.How.EITHER)), filters.single().people)
        // The box's new text reaches the view model before the chip, so the filter never holds the @word.
        assertEquals(listOf("text:lunch ", "filter"), calls)
    }

    @Test fun aFailedSearchCanBeTriedAgain() = runComposeUiTest {
        show(SearchUiState(filter = SearchFilter(text = "dog"), phase = SearchUiState.Phase.DONE, endReached = true, failed = true))
        onNodeWithText("Search didn't work. Try again").performClick()
        assertEquals(1, retries)
        assertEquals(0, loadMores)
    }

    @Test fun noPagingWhileLoading() = runComposeUiTest {
        val results = (1L..3L).map { SearchResult(item.copy(id = it), Highlighted("Walked the dog", emptyList())) }
        show(SearchUiState(filter = SearchFilter(text = "dog"), phase = SearchUiState.Phase.LOADING, results = results))
        waitForIdle()
        assertEquals(0, loadMores)
    }

    @Test fun aFailedPageOffersTryAgain() = runComposeUiTest {
        val results = (1L..3L).map { SearchResult(item.copy(id = it), Highlighted("Walked the dog", emptyList())) }
        show(SearchUiState(filter = SearchFilter(text = "dog"), phase = SearchUiState.Phase.DONE, results = results, moreFailed = true))
        waitForIdle()
        assertEquals(0, loadMores)
        onNodeWithText("Couldn't load more. Try again").performClick()
        assertEquals(1, loadMores)
    }

    @Test fun suggestionsShowingLoadNoMorePages() = runComposeUiTest {
        val results = (1L..3L).map { SearchResult(item.copy(id = it), Highlighted("Walked the dog", emptyList())) }
        show(
            SearchUiState(filter = SearchFilter(text = "@m"), phase = SearchUiState.Phase.DONE, results = results, people = listOf(sam, mira)),
            TextFieldState("@m"),
        )
        waitForIdle()
        assertEquals(0, loadMores)
    }

    @Test fun plusFilterOpensTheMenu() = runComposeUiTest {
        show(SearchUiState())
        onNodeWithText("Filter").performClick()
        listOf("Person", "Mood", "Place", "Dates").forEach { onNodeWithText(it).assertExists() }
    }

    @Test fun moreFiltersOpensScreenB() = runComposeUiTest {
        show(SearchUiState())
        onNodeWithText("More filters").performClick()
        assertEquals(1, moreFilters)
    }

    @Test fun aDatePresetSetsTheRange() = runComposeUiTest {
        show(SearchUiState())
        onNodeWithText("Filter").performClick()
        onNodeWithText("Dates").performClick()
        onNodeWithText("Last 7 days").performClick()
        assertEquals(LocalDate(2026, 12, 4), filters.single().dates?.from)
        assertEquals(LocalDate(2026, 12, 10), filters.single().dates?.to)
    }

    @Test fun aChipReadsAsRemoveNotTimes() = runComposeUiTest {
        show(SearchUiState(filter = SearchFilter(places = setOf("cafe")), phase = SearchUiState.Phase.DONE))
        val chip = onNode(hasText("~cafe", substring = true))
        chip.assert(SemanticsMatcher("click label is Remove ~cafe") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Remove ~cafe" })
        chip.assert(SemanticsMatcher("no ×") { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().none { "×" in it.text } })
        // Icons now (#123): no glyph is left anywhere, and "Filter" lost its "+ ".
        assertEquals(0, onAllNodesWithText("×", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size, "×")
        onNodeWithText("+ Filter").assertDoesNotExist()
    }

    @Test fun aLongPasteIsCutNotRefused() = runComposeUiTest {
        val text = TextFieldState()
        show(SearchUiState(), text)
        onNodeWithTag("search-field").performTextInput("word ".repeat(300))
        waitForIdle()
        assertEquals(SEARCH_TEXT_CAP, text.text.length)
    }

    @Test fun theBoxTakesFocusOnlyOnTheFirstOpening() = runComposeUiTest {
        var focusOnOpen by mutableStateOf(true)
        var shown by mutableStateOf(true)
        var requests = 0
        setContent {
            val holder = rememberSaveableStateHolder()
            // Like the back stack: the screen leaves composition while another is on top, its saved state kept.
            if (shown) holder.SaveableStateProvider("search") { FocusOnFirstOpening(focusOnOpen) { requests++ } }
        }
        waitForIdle()
        assertEquals(1, requests)
        shown = false
        waitForIdle()
        shown = true
        waitForIdle()
        assertEquals(1, requests, "coming back is not opening")
        // The last chip removed: the filter is empty again, but the screen is not opening.
        focusOnOpen = false
        waitForIdle()
        focusOnOpen = true
        waitForIdle()
        assertEquals(1, requests, "an emptied filter is not opening")
    }

    @Test fun aHandedBackFilterIsAppliedAndAlwaysCleared() {
        val applied = mutableListOf<SearchFilter>()
        var cleared = 0
        takeMoreFiltersResult(Json.encodeToString(SearchFilter(places = setOf("cafe"))), { applied += it }, { cleared++ })
        takeMoreFiltersResult("not json", { applied += it }, { cleared++ })
        takeMoreFiltersResult(null, { applied += it }, { cleared++ })
        assertEquals(listOf(SearchFilter(places = setOf("cafe"))), applied)
        assertEquals(2, cleared)
    }
}
