package com.lattice.features.journal.search

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.search.Highlighted
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.theme.LatticeTheme
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class SearchContentTest {
    private val sam = PersonSummary(1, "Sam Ito", "sam", null)
    private val mira = PersonSummary(2, "Mira Calder", "mira", null)
    private val item = TimelineItem(
        id = 7, kind = EntryKind.ENTRY, occurredAt = Instant.parse("2026-12-03T09:30:00Z"), localDate = LocalDate(2026, 12, 3),
        mood = null, text = "Walked the dog", trackers = emptyList(), withPeople = emptyList(), mentioned = emptyList(),
    )

    private var filters = mutableListOf<SearchFilter>()
    private var opened = mutableListOf<Long>()
    private var calls = mutableListOf<String>()
    private var loadMores = 0
    private var moreFilters = 0
    private var retries = 0

    private fun androidx.compose.ui.test.ComposeUiTest.show(state: SearchUiState, text: TextFieldState = TextFieldState()) {
        setContent {
            LatticeTheme {
                SearchContent(
                    state = state,
                    textState = text,
                    today = LocalDate(2026, 12, 10),
                    onBack = {},
                    onOpen = { opened += it },
                    onText = { calls += "text:$it" },
                    onFilter = { filters += it; calls += "filter" },
                    onLoadMore = { loadMores++ },
                    onMoreFilters = { moreFilters++ },
                    onRetry = { retries++ },
                    suggestPeople = { p -> listOf(sam, mira).filter { it.handle.startsWith(p) } },
                    photo = { _, _, _ -> },
                )
            }
        }
    }

    @Test fun idleShowsThePrompt() = runComposeUiTest {
        show(SearchUiState())
        onNodeWithText("Search your journal").assertExists()
    }

    @Test fun noMatchesShowsNoEntriesMatch() = runComposeUiTest {
        show(SearchUiState(filter = SearchFilter(text = "kayak"), phase = SearchUiState.Phase.DONE, endReached = true))
        onNodeWithText("No entries match").assertExists()
    }

    @Test fun aResultOpensItsEntry() = runComposeUiTest {
        show(
            SearchUiState(
                filter = SearchFilter(text = "dog"), phase = SearchUiState.Phase.DONE, endReached = true,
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
        show(SearchUiState(filter = SearchFilter(text = "@m"), phase = SearchUiState.Phase.DONE, results = results, people = listOf(sam, mira)), TextFieldState("@m"))
        waitForIdle()
        assertEquals(0, loadMores)
    }

    @Test fun plusFilterOpensTheMenu() = runComposeUiTest {
        show(SearchUiState())
        onNodeWithText("+ Filter").performClick()
        listOf("Person", "Mood", "Place", "Kind", "Dates").forEach { onNodeWithText(it).assertExists() }
    }

    @Test fun moreFiltersOpensScreenB() = runComposeUiTest {
        show(SearchUiState())
        onNodeWithText("More filters").performClick()
        assertEquals(1, moreFilters)
    }

    @Test fun aDatePresetSetsTheRange() = runComposeUiTest {
        show(SearchUiState())
        onNodeWithText("+ Filter").performClick()
        onNodeWithText("Dates").performClick()
        onNodeWithText("Last 7 days").performClick()
        assertEquals(LocalDate(2026, 12, 4), filters.single().dates?.from)
        assertEquals(LocalDate(2026, 12, 10), filters.single().dates?.to)
    }
}
