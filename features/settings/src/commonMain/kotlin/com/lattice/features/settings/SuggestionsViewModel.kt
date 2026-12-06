package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.ai.NanoInitResult
import com.lattice.core.ai.NanoInitializer
import com.lattice.core.data.settings.SuggestionSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The state of Gemini Nano on this phone, as the Suggestions page words it. */
sealed class NanoStatus {
    data object Checking : NanoStatus()
    data class Downloading(val pct: Int) : NanoStatus()
    data object Ready : NanoStatus()
    data object NotSupported : NanoStatus()
    /** [reason] is a plain-English fragment that completes "Couldn't set up suggestions: ...". */
    data class Failed(val reason: String) : NanoStatus()

    val text: String
        get() = when (this) {
            Checking -> "Checking\u2026"
            is Downloading -> "Downloading $pct%"
            Ready -> "Ready"
            NotSupported -> "Not available on this phone"
            is Failed -> "Couldn't set up suggestions: $reason"
        }
}

data class SuggestionsUiState(val enabled: Boolean = false, val status: NanoStatus? = null, val loaded: Boolean = false)

interface SuggestionsActions {
    fun setEnabled(enabled: Boolean)
}

class SuggestionsViewModel(
    private val settings: SuggestionSettings,
    private val nano: NanoInitializer,
) : ViewModel(), SuggestionsActions {
    private val status = MutableStateFlow<NanoStatus?>(null)
    private var initJob: Job? = null

    val state: StateFlow<SuggestionsUiState> = combine(settings.enabled, status) { on, s ->
        SuggestionsUiState(enabled = on, status = if (on) s else null, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SuggestionsUiState())

    init {
        // Opening the page while suggestions are on re-checks.
        viewModelScope.launch { if (settings.enabled.first()) startInit() }
    }

    override fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settings.setEnabled(enabled)
            if (enabled) {
                startInit()
            } else {
                initJob?.cancel()
                initJob = null
                status.value = null
            }
        }
    }

    private fun startInit() {
        initJob?.cancel()
        status.value = NanoStatus.Checking
        initJob = viewModelScope.launch {
            try {
                nano.initNanoFlow().collect { result ->
                    status.value = when (result) {
                        is NanoInitResult.Downloading -> NanoStatus.Downloading(result.progressPct)
                        is NanoInitResult.Success -> NanoStatus.Ready
                        NanoInitResult.NotSupported -> NanoStatus.NotSupported
                        is NanoInitResult.Failed -> NanoStatus.Failed(result.reason)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status.value = NanoStatus.Failed("something went wrong. Try again later")
            }
        }
    }
}
