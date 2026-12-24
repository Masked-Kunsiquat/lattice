package com.lattice.features.settings.faces

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.settings_save_failed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [selected] is null until the stored style is read; [message] is a one-shot snackbar line (a failed save). */
data class MoodFacesUiState(val selected: MoodFaceStyle? = null, val message: UiText? = null)

interface MoodFacesActions {
    fun choose(style: MoodFaceStyle)
}

/** The Mood faces page (#132): a tap saves at once, and the page shows what is stored, so a failed save leaves the old style selected. */
class MoodFacesViewModel(private val settings: AppearanceSettings) : ViewModel(), MoodFacesActions {
    private val message = MutableStateFlow<UiText?>(null)

    val state: StateFlow<MoodFacesUiState> = combine(
        settings.moodFaces.catch { e ->
            if (e is CancellationException) throw e
            emit(MoodFaceStyle.DEFAULT)
        },
        message,
    ) { style, text -> MoodFacesUiState(style, text) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, MoodFacesUiState())

    override fun choose(style: MoodFaceStyle) {
        viewModelScope.launch {
            try {
                settings.setMoodFaces(style)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message.value = uiText(Res.string.settings_save_failed)
            }
        }
    }

    /** The screen has shown [MoodFacesUiState.message]. */
    fun messageShown() {
        message.value = null
    }
}
