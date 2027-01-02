package com.lattice.features.journal.search

import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.search.Highlighted
import com.lattice.core.data.search.MeaningProgress
import com.lattice.core.data.search.SearchFilter
import kotlinx.datetime.TimeZone

/** One search result: the entry and its text cut and marked for the query. */
data class SearchResult(val item: TimelineItem, val text: Highlighted)

/**
 * The search screen. [phase] is IDLE while [filter] is empty (nothing searched yet), LOADING while
 * the first page loads, DONE after; [failed] says the last search could not run. [people] and
 * [places] feed the `@` suggestions and the quick pickers.
 */
data class SearchUiState(
    val filter: SearchFilter = SearchFilter(),
    val phase: Phase = Phase.IDLE,
    val results: List<SearchResult> = emptyList(),
    val endReached: Boolean = false,
    val failed: Boolean = false,
    /** The next page could not load; the rows shown stay, and the list offers to try again. */
    val moreFailed: Boolean = false,
    /** Entries close in meaning to the text, the closest first (#73): a second list, never mixed with [results]. */
    val related: List<SearchResult> = emptyList(),
    /** While older entries are still being read for [related]: how far that is. */
    val gettingReady: MeaningProgress? = null,
    val people: List<PersonSummary> = emptyList(),
    val places: List<String> = emptyList(),
    /** Every tracker, archived included, to name tracker chips. */
    val trackers: List<TrackerEntity> = emptyList(),
    val zone: TimeZone = TimeZone.UTC,
) {
    enum class Phase { IDLE, LOADING, DONE }
}
