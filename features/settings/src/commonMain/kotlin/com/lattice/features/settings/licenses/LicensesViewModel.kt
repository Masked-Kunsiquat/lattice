package com.lattice.features.settings.licenses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LicensesUiState {
    data object Loading : LicensesUiState
    data class Loaded(val libraries: List<OpenSourceLibrary>) : LicensesUiState
    data object Failed : LicensesUiState
}

/** Reads the license list once (#134). */
class LicensesViewModel(private val source: LicenseSource) : ViewModel() {
    private val _state = MutableStateFlow<LicensesUiState>(LicensesUiState.Loading)
    val state: StateFlow<LicensesUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = try {
                LicensesUiState.Loaded(withContext(Dispatchers.Default) { parseLicenses(source.read()) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The screen says the list couldn't be read; there is nothing else to do with it.
                LicensesUiState.Failed
            }
        }
    }
}
