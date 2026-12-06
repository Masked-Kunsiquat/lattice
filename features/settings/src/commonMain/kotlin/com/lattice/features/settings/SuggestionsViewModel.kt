package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.ai.NanoInitResult
import com.lattice.core.ai.NanoInitializer
import com.lattice.core.data.settings.SuggestionSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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

data class SuggestionsUiState(
    val enabled: Boolean = false,
    val status: NanoStatus? = null,
    val loaded: Boolean = false,
    /** The setting could not be read: the page shows a message and Retry, not the switch. */
    val loadError: Boolean = false,
    /** One-shot snackbar text (a failed save); the screen calls [SuggestionsViewModel.messageShown]. */
    val message: String? = null,
)

interface SuggestionsActions {
    fun setEnabled(enabled: Boolean)
    /** Reads the setting again after [SuggestionsUiState.loadError]. */
    fun retryLoad()
    /** Runs the Nano setup again after [NanoStatus.Failed]. */
    fun retrySetup()
}

@OptIn(ExperimentalCoroutinesApi::class)
class SuggestionsViewModel(
    private val settings: SuggestionSettings,
    private val nano: NanoInitializer,
) : ViewModel(), SuggestionsActions {
    private val status = MutableStateFlow<NanoStatus?>(null)
    private val message = MutableStateFlow<String?>(null)
    // Each Retry re-subscribes to the preference.
    private val attempt = MutableStateFlow(0)
    // The recheck's own read failed (even if the state's read succeeded): offer Retry, never a bare "on".
    private val recheckFailed = MutableStateFlow(false)
    private var initJob: Job? = null

    /** The stored setting; null when it could not be read (never a default: that would read as "off"). */
    private val stored: Flow<Boolean?> = attempt.flatMapLatest {
        settings.enabled.map<Boolean, Boolean?> { it }.catch { e ->
            if (e is CancellationException) throw e
            emit(null)
        }
    }

    val state: StateFlow<SuggestionsUiState> = combine(stored, status, message, recheckFailed) { on, s, text, failed ->
        if (on == null || failed) {
            SuggestionsUiState(loadError = true, message = text)
        } else {
            SuggestionsUiState(enabled = on, status = if (on) s else null, loaded = true, message = text)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SuggestionsUiState())

    init {
        // Opening the page while suggestions are on re-checks.
        recheckIfOn()
    }

    /** Starts the Nano check if the stored setting is on; an unreadable setting shows on the page instead. */
    private fun recheckIfOn() {
        viewModelScope.launch {
            val on = try {
                settings.enabled.first()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recheckFailed.value = true // Retry reads again
                return@launch
            }
            recheckFailed.value = false
            if (on) startInit()
        }
    }

    override fun retryLoad() {
        attempt.update { it + 1 }
        recheckIfOn()
    }

    override fun retrySetup() {
        if (status.value is NanoStatus.Failed) recheckIfOn()
    }

    /** The screen has shown [SuggestionsUiState.message]. */
    fun messageShown() {
        message.value = null
    }

    override fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                settings.setEnabled(enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message.value = "Couldn't save that setting."
                return@launch
            }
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
