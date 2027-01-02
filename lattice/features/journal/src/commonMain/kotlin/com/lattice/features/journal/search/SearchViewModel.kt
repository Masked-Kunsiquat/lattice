package com.lattice.features.journal.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.search.ENOUGH_WITH_WORDS
import com.lattice.core.data.search.Highlighted
import com.lattice.core.data.search.MAX_SEARCH_PAGE
import com.lattice.core.data.search.MeaningProgress
import com.lattice.core.data.search.MeaningRepository
import com.lattice.core.data.search.RelatedEntry
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.SearchRepository
import com.lattice.core.data.search.highlightRendered
import com.lattice.core.data.search.partRendered
import com.lattice.core.data.search.searchedWords
import com.lattice.core.data.time.AppClock
import com.lattice.core.ui.components.peopleMatching
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import shared.base.result.DataResult

/** The saved-state key holding the filter as JSON, so it survives process death. */
internal const val SEARCH_FILTER_KEY = "search_filter"

/** The route argument of `SearchDestination`: a starting filter as JSON. */
private const val START_FILTER_KEY = "filter"

internal const val SEARCH_PAGE = 50

/**
 * The most text the box holds. Only the first 32 words count anyway, and the text is kept in saved
 * state up to three times (the box, the filter, screen B's route and draft): a pasted note must not
 * overflow the Bundle when the app goes to the background.
 */
internal const val SEARCH_TEXT_CAP = 1_000

/** Where text is cut to [SEARCH_TEXT_CAP]: never inside a surrogate pair. */
internal fun searchTextCut(s: CharSequence): Int = when {
    s.length <= SEARCH_TEXT_CAP -> s.length
    s[SEARCH_TEXT_CAP - 1].isHighSurrogate() -> SEARCH_TEXT_CAP - 1
    else -> SEARCH_TEXT_CAP
}

/** How long typing must pause before the text is searched. */
internal const val TYPING_DEBOUNCE_MS = 200L

/** While older entries are being read, how long to wait before looking for related ones among them again. */
private const val LOOK_AGAIN_MS = 2_000L

/** A few new or changed entries are ready in a moment: not worth telling. */
private const val FEW_ENTRIES = 20

/**
 * The journal search (#39, screen A). Holds one [SearchFilter]: typed text applies after
 * [TYPING_DEBOUNCE_MS], everything else ([setFilter]) at once. Results load [SEARCH_PAGE] at a
 * time; a newer filter always wins over a slower older query. Never logs the text or results.
 */
@OptIn(FlowPreview::class)
class SearchViewModel(
    private val handle: SavedStateHandle,
    private val search: SearchRepository,
    people: PeopleRepository,
    trackers: TrackerRepository,
    private val clock: AppClock,
    journal: JournalRepository,
    private val meaning: MeaningRepository,
) : ViewModel() {
    /** A page of results; [filter] is the one it was searched for (null: none yet), [run] its [generation]. */
    private data class Page(
        val phase: SearchUiState.Phase,
        val filter: SearchFilter? = null,
        val items: List<TimelineItem> = emptyList(),
        val endReached: Boolean = false,
        val failed: Boolean = false,
        val moreFailed: Boolean = false,
        val run: Int = 0,
    )

    /** What is close in meaning to [filter]'s text. */
    private class Related(val filter: SearchFilter, val entries: List<RelatedEntry>, val progress: MeaningProgress)

    private val related = MutableStateFlow<Related?>(null)

    /**
     * The model is open: only while the screen is in front and has words to search for. Nothing looks for related entries
     * otherwise, so on a phone that can't open it, search works as if there were none.
     */
    private val modelOpen = MutableStateFlow(false)

    /** The screen is on top. */
    private val inFront = MutableStateFlow(false)

    private val filter = MutableStateFlow(restore())
    private val text = MutableStateFlow(filter.value.text)
    private val page = MutableStateFlow(Page(if (filter.value.isEmpty) SearchUiState.Phase.IDLE else SearchUiState.Phase.LOADING))
    private val places = MutableStateFlow<List<String>>(emptyList())

    // Excerpts already worked out for this query and these names: another page, or any other change,
    // reuses them instead of highlighting every loaded row again. Only touched from [state]'s collector.
    private var excerptQuery: String? = null
    private var excerptNames: Map<String, String>? = null
    private var excerptAlsoNamed: Map<String, List<String>> = emptyMap()
    private val excerpts = HashMap<String, Highlighted>()

    /** Bumped by every first-page load, so a page that loads for an older one is dropped. */
    private var generation = 0

    /** The generation a page is loading for, if any: a page for an older filter never blocks the current one. */
    private var loadingFor: Int? = null
    private var resumedOnce = false

    /** The screen is not on top (an entry or More filters is). */
    private var away = false

    /** Filters were handed back while away: they searched (or needed nothing), so the coming resume skips its refresh. */
    private var skipNextRefresh = false

    val state: StateFlow<SearchUiState> = combine(
        filter,
        combine(page, related, ::Pair),
        combine(people.people(), journal.handleNames(), journal.searchNames(), ::Triple),
        places,
        trackers.all(),
    ) {
            f,
            (loaded, close),
            (everyone, names, alsoNamed),
            placeList,
            trackerList,
        ->
        // A page searched for another filter is never shown under this one: it loads from nothing (a refresh keeps its filter, so its rows stay).
        val p = when {
            loaded.filter == f -> loaded
            f.isEmpty -> Page(SearchUiState.Phase.IDLE)
            else -> Page(SearchUiState.Phase.LOADING)
        }
        // A refresh keeps the related entries until it has new ones, but none that is among the results by now.
        val near = close?.takeIf { it.filter == f && !p.failed && p.items.size < ENOUGH_WITH_WORDS }
        val withWords = p.items.mapTo(HashSet()) { it.id }
        SearchUiState(
            filter = f,
            phase = p.phase,
            // Rows show tokens as the timeline does (#129): a handle as its person's name.
            results = p.items.map { SearchResult(it, excerpt(it.text, f.text, names, alsoNamed)) },
            endReached = p.endReached,
            failed = p.failed,
            moreFailed = p.moreFailed,
            related = near?.entries.orEmpty().filter { it.item.id !in withWords }.map { SearchResult(it.item, partRendered(it.item.text, it.part, names)) },
            gettingReady = near?.progress?.takeIf { it.total - it.ready > FEW_ENTRIES },
            people = everyone,
            places = placeList,
            trackers = trackerList,
            zone = clock.timeZone(),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SearchUiState(filter = filter.value, zone = clock.timeZone()))

    init {
        viewModelScope.launch {
            // The first value is the filter's own text: applying it again changes nothing (equal values are skipped).
            text.debounce(TYPING_DEBOUNCE_MS).collect { t -> filter.update { it.copy(text = t) } }
        }
        viewModelScope.launch {
            filter.collectLatest { f ->
                handle[SEARCH_FILTER_KEY] = Json.encodeToString(f)
                firstPage(f, SEARCH_PAGE)
            }
        }
        viewModelScope.launch {
            combine(page, modelOpen) { p, open -> p.takeIf { open && mayHaveRelated(it) } }
                .distinctUntilChanged { a, b -> a?.run == b?.run }
                .collectLatest { p -> p?.filter?.let { findRelated(it) } }
        }
        viewModelScope.launch {
            // Opening the model takes longer than a question, so it stays open from the first to the last.
            combine(inFront, filter) { front, f -> front && searchedWords(f.text) > 0 }.distinctUntilChanged().collectLatest { needed ->
                if (!needed) return@collectLatest
                try {
                    // An answer means it can't be opened; the next time search comes to the front, it is tried again.
                    val _ = meaning.keepOpen { modelOpen.value = true }
                } finally {
                    modelOpen.value = false
                }
            }
        }
        loadPlaces()
    }

    private fun mayHaveRelated(p: Page): Boolean =
        p.phase == SearchUiState.Phase.DONE && !p.failed && p.items.size < ENOUGH_WITH_WORDS && searchedWords(p.filter?.text.orEmpty()) > 0

    /** Related entries for a finished search, and again every [LOOK_AGAIN_MS] while older ones are still being read. */
    private suspend fun findRelated(f: SearchFilter) {
        meaning.progress().conflate().collect { progress ->
            // Without related entries the search itself still stands, so a failure only leaves them out.
            related.value = (meaning.related(f) as? DataResult.Success)?.let { Related(f, it.data, progress) }
            if (!progress.isDone) delay(LOOK_AGAIN_MS)
        }
    }

    fun today(): LocalDate = clock.today()

    private fun excerpt(text: String, query: String, names: Map<String, String>, alsoNamed: Map<String, List<String>>): Highlighted {
        if (query != excerptQuery || names != excerptNames || alsoNamed != excerptAlsoNamed) {
            excerpts.clear()
            excerptQuery = query
            excerptNames = names
            excerptAlsoNamed = alsoNamed
        }
        return excerpts.getOrPut(text) { highlightRendered(text, query, names, alsoNamed) }
    }

    /** The search box's text; it is searched once typing pauses. */
    fun onText(value: String) {
        text.value = value.take(searchTextCut(value))
    }

    /** Applies [next] at once, keeping the box's latest text (typed text is the box's to set). */
    fun setFilter(next: SearchFilter) {
        filter.value = next.copy(text = text.value)
    }

    /** The filter with what the box shows now, typed text not yet searched included: screen B counts with it. */
    fun filterWithBoxText(): SearchFilter = filter.value.copy(text = text.value)

    /** Appends the next page (or retries a failed one); ignored while one is loading, before the first page, or at the end. */
    fun loadMore() {
        val current = page.value
        val gen = generation
        val f = filter.value
        // Not on a page of an older filter: its next rows would be appended under this one.
        if (loadingFor == gen || current.filter != f || current.phase != SearchUiState.Phase.DONE || current.endReached || current.failed) return
        loadingFor = gen
        page.value = current.copy(moreFailed = false)
        viewModelScope.launch {
            try {
                val r = search.search(f, SEARCH_PAGE, current.items.size)
                if (gen != generation) return@launch
                page.value = if (r is DataResult.Success) {
                    val known = current.items.mapTo(HashSet()) { it.id }
                    val more = r.data.filter { it.id !in known }
                    current.copy(items = current.items + more, endReached = r.data.size < SEARCH_PAGE, moreFailed = false)
                } else {
                    current.copy(moreFailed = true)
                }
            } finally {
                if (loadingFor == gen) loadingFor = null
            }
        }
    }

    /**
     * The screen came to the front. The first time is its opening, which already searched; later
     * ones (back from an entry that may have changed) search again. Kept here, not in the
     * composition, because the screen leaves composition while an entry is open. [filtersHandedBack]:
     * screen B handed filters back, which search on their own.
     */
    fun onScreenResumed(filtersHandedBack: Boolean = false) {
        // Back from More filters with its filters, pending or already taken: [takeHandBack] searches what is needed.
        val skip = filtersHandedBack || skipNextRefresh
        skipNextRefresh = false
        away = false
        inFront.value = true
        if (resumedOnce && !skip) refresh()
        resumedOnce = true
    }

    fun onScreenPaused() {
        away = true
        inFront.value = false
    }

    /**
     * Screen B's filters, handed back. A changed filter searches at once. An unchanged one searches
     * nothing (screen B changes no entries), unless its search had failed: that one tries again.
     */
    fun takeHandBack(next: SearchFilter) {
        val before = filter.value
        setFilter(next)
        if (filter.value == before && page.value.failed) refresh()
        if (away) skipNextRefresh = true
    }

    /** Runs the search again (the screen came back to the front), keeping as many rows as are shown. */
    fun refresh() {
        val f = filter.value
        val size = maxOf(SEARCH_PAGE, page.value.items.size)
        viewModelScope.launch { firstPage(f, size) }
        loadPlaces()
    }

    /** People whose handle, or a word of whose name, starts with [prefix]: live people first. */
    fun suggestPeople(prefix: String): List<PersonSummary> = peopleMatching(state.value.people, prefix)

    private suspend fun firstPage(f: SearchFilter, size: Int) {
        val gen = ++generation
        if (page.value.filter != f) related.value = null
        if (f.isEmpty) {
            page.value = Page(SearchUiState.Phase.IDLE, f)
            return
        }
        // The same filter again (a refresh) keeps its rows while it loads; another one starts from nothing.
        page.update { if (it.filter == f) it.copy(phase = SearchUiState.Phase.LOADING, failed = false) else Page(SearchUiState.Phase.LOADING, f) }
        // The repository returns at most MAX_SEARCH_PAGE rows, so a longer reload is not the end when it fills that.
        val asked = minOf(size, MAX_SEARCH_PAGE)
        val r = search.search(f, asked, 0)
        if (gen != generation) return
        page.value = when (r) {
            is DataResult.Success -> Page(SearchUiState.Phase.DONE, f, r.data, endReached = r.data.size < asked, run = gen)
            else -> Page(SearchUiState.Phase.DONE, f, endReached = true, failed = true, run = gen)
        }
    }

    private fun loadPlaces() {
        viewModelScope.launch {
            (search.usedTokens(ContextKind.PLACE) as? DataResult.Success)?.let { places.value = it.data }
        }
    }

    /** The screen's own filter (process death) wins; then the one it was opened with (`SearchDestination.filter`); then none. */
    private fun restore(): SearchFilter =
        decode(handle.get<String>(SEARCH_FILTER_KEY)) ?: decode(handle.get<String>(START_FILTER_KEY)) ?: SearchFilter()

    private fun decode(json: String?): SearchFilter? = json?.let { runCatching { Json.decodeFromString<SearchFilter>(it) }.getOrNull() }
}
