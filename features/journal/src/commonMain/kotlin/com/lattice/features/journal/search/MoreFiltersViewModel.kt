package com.lattice.features.journal.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.SearchRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json

/** The route argument: screen A's whole filter as JSON, its text included, so the count is right. */
internal const val MORE_FILTERS_ARG = "filter"

/** Where the draft is kept, so it survives process death (it wins over the route argument). */
internal const val MORE_FILTERS_DRAFT_KEY = "more_filters_draft"

/**
 * Screen B (#39): [draft] is every filter at once; [count] is how many entries it finds, null while
 * it loads or when the draft is empty. [people], [trackers], [places] and [contexts] are the choices.
 */
data class MoreFiltersUiState(
    val draft: SearchFilter = SearchFilter(),
    val count: Int? = null,
    val people: List<PersonSummary> = emptyList(),
    val trackers: List<TrackerEntity> = emptyList(),
    val places: List<String> = emptyList(),
    val contexts: List<String> = emptyList(),
)

/** "More filters": edits a draft of screen A's filter and counts it live. Never logs the filter or the count. */
@OptIn(ExperimentalCoroutinesApi::class)
class MoreFiltersViewModel(
    private val handle: SavedStateHandle,
    private val search: SearchRepository,
    people: PeopleRepository,
    trackers: TrackerRepository,
    private val clock: AppClock,
) : ViewModel() {
    private val draft = MutableStateFlow(decode(handle[MORE_FILTERS_DRAFT_KEY]) ?: decode(handle[MORE_FILTERS_ARG]) ?: SearchFilter())
    private val tokens = MutableStateFlow(Pair(emptyList<String>(), emptyList<String>()))

    private val count = draft.mapLatest { f ->
        f to if (f.isEmpty) null else (search.count(f) as? DataResult.Success)?.data
    }

    val state: StateFlow<MoreFiltersUiState> =
        // Each source starts with a value of its own, so an edit shows at once instead of waiting for the first query.
        combine(draft, count.onStart<Pair<SearchFilter?, Int?>> { emit(null to null) }, people.people().onStart { emit(emptyList()) }, trackers.all().onStart { emit(emptyList()) }, tokens) { f, (counted, n), everyone, trackerList, (places, contexts) ->
            MoreFiltersUiState(
                draft = f,
                // Only the count of the draft on screen: an older one would show a wrong number while the new count runs.
                count = n.takeIf { counted == f },
                people = everyone.sortedBy { it.archived },
                trackers = trackerList.sortedBy { it.archived },
                places = places,
                contexts = contexts,
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, MoreFiltersUiState(draft = draft.value))

    init {
        viewModelScope.launch {
            val places = (search.usedTokens(ContextKind.PLACE) as? DataResult.Success)?.data.orEmpty()
            val contexts = (search.usedTokens(ContextKind.CONTEXT) as? DataResult.Success)?.data.orEmpty()
            tokens.value = places to contexts
        }
    }

    fun today(): LocalDate = clock.today()

    fun edit(change: (SearchFilter) -> SearchFilter) = save(draft.updateAndGet(change))

    fun clear() = save(draft.updateAndGet { it.clearedKeepingText() })

    /** Kept on every change, at once, so a kill right after a tap restores it. */
    private fun save(f: SearchFilter) {
        handle[MORE_FILTERS_DRAFT_KEY] = Json.encodeToString(f)
    }

    private fun decode(json: String?): SearchFilter? =
        json?.let { runCatching { Json.decodeFromString<SearchFilter>(it) }.getOrNull() }
}
