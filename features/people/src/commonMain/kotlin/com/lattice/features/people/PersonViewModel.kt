package com.lattice.features.people

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.PersonPage
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [page] is null before [loaded], and again once the person is deleted. */
data class PersonUiState(val page: PersonPage? = null, val loaded: Boolean = false)

class PersonViewModel(private val people: PeopleRepository) : ViewModel() {
    private val personId = MutableStateFlow<Long?>(null)

    /** Points the ViewModel at a person; the screen calls it with its route id. */
    fun open(id: Long) {
        personId.value = id
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<PersonUiState> = personId.filterNotNull()
        .flatMapLatest { id -> people.page(id).map { PersonUiState(it, loaded = true) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PersonUiState())

    private val _editError = MutableStateFlow<EditError?>(null)
    val editError: StateFlow<EditError?> = _editError.asStateFlow()

    fun clearEditError() {
        _editError.value = null
    }

    /** Renames the person and makes [handle] primary; [onSaved] runs on success, otherwise [editError] says why not. */
    fun save(name: String, handle: String, onSaved: () -> Unit) {
        val id = personId.value ?: return
        _editError.value = validateEdit(name, handle)
        if (_editError.value != null) return
        viewModelScope.launch {
            val result = people.rename(id, name, handle)
            _editError.value = result.editErrorOrNull()
            if (result is DataResult.Success) onSaved()
        }
    }

    private val _message = MutableStateFlow<String?>(null)

    /** A one-line failure for the screen to show, or null. */
    val message: StateFlow<String?> = _message.asStateFlow()

    fun clearMessage() {
        _message.value = null
    }

    fun setArchived(archived: Boolean) {
        val id = personId.value ?: return
        viewModelScope.launch {
            try {
                people.setArchived(id, archived)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = if (archived) "Could not archive." else "Could not unarchive."
            }
        }
    }

    /** Deletes the person; their entries stay. The page flow then emits null and the screen leaves. */
    fun delete() {
        val id = personId.value ?: return
        viewModelScope.launch {
            if (people.delete(id) is DataResult.Error) _message.value = "Could not delete."
        }
    }
}
