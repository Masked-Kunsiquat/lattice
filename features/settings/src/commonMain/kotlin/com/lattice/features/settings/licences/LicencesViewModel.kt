package com.lattice.features.settings.licences

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LicencesUiState {
    data object Loading : LicencesUiState
    data class Loaded(val libraries: List<OpenSourceLibrary>) : LicencesUiState
    data object Failed : LicencesUiState
}

/** Reads the licence list once (#134). */
class LicencesViewModel(private val source: LicenceSource) : ViewModel() {
    private val _state = MutableStateFlow<LicencesUiState>(LicencesUiState.Loading)
    val state: StateFlow<LicencesUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = try {
                LicencesUiState.Loaded(withContext(Dispatchers.Default) { parseLicences(source.read()) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The screen says the list couldn't be read; there is nothing else to do with it.
                LicencesUiState.Failed
            }
        }
    }
}
