package com.lattice.features.people

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
)

class PeopleListViewModel(
    private val people: PeopleRepository,
    relationships: RelationshipRepository,
) : ViewModel() {
    private val labelFilter = MutableStateFlow<Long?>(null)

    // A filter on a label that has since been deleted falls back to All.
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<PeopleListUiState> = combine(labelFilter, relationships.labels()) { filter, labels ->
        filter?.takeIf { id -> labels.any { it.id == id } } to labels
    }
        .flatMapLatest { (filter, labels) ->
            people.people(filter).map { all ->
                val (archived, active) = all.partition { it.archived }
                PeopleListUiState(active, archived, labels, filter, loaded = true)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PeopleListUiState())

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

/** Lowercased name reduced to letters, digits and `_`: "Zoë Ann" becomes "zoëann". */
fun suggestHandle(name: String): String =
    name.lowercase().filter { it.isLetterOrDigit() || it == '_' }
