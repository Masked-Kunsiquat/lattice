package com.lattice.features.people

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.PeopleSort
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.ui.components.personMatches
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/**
 * [loaded] separates "still reading" from a genuinely empty list. [labels] are the filter chips;
 * [labelFilter] is the chosen one, or null for All.
 */
data class PeopleListUiState(
    val active: List<PersonSummary> = emptyList(),
    val archived: List<PersonSummary> = emptyList(),
    val labels: List<RelationshipLabel> = emptyList(),
    val labelFilter: Long? = null,
    val loaded: Boolean = false,
    val today: LocalDate = LocalDate(1970, 1, 1),
    /** True while the search box holds at least one word. */
    val searching: Boolean = false,
    /** True when any person exists at all, whatever the search and the label filter hide. */
    val anyone: Boolean = false,
    val sort: PeopleSort = PeopleSort.DEFAULT,
)

/** The People list's state, and the check-in's people picker's (#199), each screen with its own. */
class PeopleListViewModel(
    private val people: PeopleRepository,
    relationships: RelationshipRepository,
    private val savedState: SavedStateHandle,
    private val clock: AppClock,
    private val appearance: AppearanceSettings? = null,
) : ViewModel() {
    private val labelFilter = MutableStateFlow<Long?>(null)
    private val day = MutableStateFlow(clock.today())

    /** The search box text, kept across a process death; a separate flow so the field updates at once. */
    val search: StateFlow<String> = savedState.getStateFlow(SEARCH_KEY, "")

    fun setSearch(text: String) {
        savedState[SEARCH_KEY] = text
    }

    /** A choice that could not be stored, and the stored one it was made over: it holds until another is stored. */
    private data class UnstoredSort(val sort: PeopleSort, val over: PeopleSort)

    private val storedSort = appearance?.peopleSort ?: flowOf(PeopleSort.DEFAULT)
    private val unstoredSort = MutableStateFlow<UnstoredSort?>(null)
    private val sort = combine(unstoredSort, storedSort) { unstored, stored -> unstored?.sort ?: stored }

    init {
        // For as long as the screen exists, shown or not: another screen may store a choice over this one.
        viewModelScope.launch {
            storedSort.collect { stored -> unstoredSort.update { it?.takeIf { unstored -> unstored.over == stored } } }
        }
    }

    /** Orders the list by [sort] and remembers it. */
    fun setSort(sort: PeopleSort) {
        viewModelScope.launch {
            val stored = appearance != null && try {
                appearance.setPeopleSort(sort)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            unstoredSort.value = if (stored) null else UnstoredSort(sort, over = storedSort.first())
        }
    }

    /** Reads today's date again (on resume). */
    fun refreshDay() {
        day.value = clock.today()
    }

    // A filter on a label that has since been deleted falls back to All.
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<PeopleListUiState> = combine(labelFilter, relationships.labels()) { filter, labels ->
        filter?.takeIf { id -> labels.any { it.id == id } } to labels
    }
        .flatMapLatest { (filter, labels) ->
            combine(people.people(filter), people.people(null), search, day, sort) { shown, everyone, text, today, sort ->
                val words = searchWords(text)
                val matching = if (words.isEmpty()) shown else shown.filter { p -> words.all { personMatches(p, it) } }
                val (archived, active) = sort.sort(matching).partition { it.archived }
                PeopleListUiState(
                    active,
                    archived,
                    labels,
                    filter,
                    loaded = true,
                    today = today,
                    searching = words.isNotEmpty(),
                    anyone = everyone.isNotEmpty(),
                    sort = sort,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PeopleListUiState(today = day.value))

    /** Shows only people with [labelId]; null shows everyone. */
    fun setLabelFilter(labelId: Long?) {
        labelFilter.value = labelId
    }

    private val _editError = MutableStateFlow<EditError?>(null)
    val editError: StateFlow<EditError?> = _editError.asStateFlow()

    fun clearEditError() {
        _editError.value = null
    }

    /** Adds a person; [onCreated] runs with the new id, otherwise [editError] says why not. */
    fun create(name: String, handle: String, onCreated: (Long) -> Unit) {
        _editError.value = validateEdit(name, handle)
        if (_editError.value != null) return
        viewModelScope.launch {
            val result = people.create(name, handle)
            _editError.value = result.editErrorOrNull()
            if (result is DataResult.Success) onCreated(result.data)
        }
    }
}

private const val SEARCH_KEY = "people_search"

/** The words of a search box: trimmed, split on whitespace, leading `@`s dropped, empty words gone. */
internal fun searchWords(text: String): List<String> =
    text.trim().split(Regex("\\s+")).map { it.trimStart('@') }.filter { it.isNotEmpty() }

/** Lowercased name reduced to letters, digits and `_`: "Zoë Ann" becomes "zoëann". */
fun suggestHandle(name: String): String =
    name.lowercase().filter { it.isLetterOrDigit() || it == '_' }
