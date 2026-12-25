package com.lattice.features.people.photo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.photos.PhotoPreview
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import com.lattice.core.ui.photos.PickedPhotos
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.refusalText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.text.uiText
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.photo_could_not_remove
import com.lattice.features.people.resources.photo_could_not_save
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where a person's new photo is: not picked, being read, or open on the crop ([saving] while it is stored). */
sealed interface Stage {
    data object None : Stage
    data object Reading : Stage
    data class Cropping(val preview: PhotoPreview, val saving: Boolean = false) : Stage
}

/** [message] is a failure to show: on the crop's save bar while it is open, else on the page. */
data class PersonPhotoUiState(val stage: Stage = Stage.None, val message: UiText? = null)

/**
 * Setting, replacing and removing a person's photo (#128). The picked photo's bytes live only here,
 * in memory: a rotation keeps them, a process death drops them and the person is unchanged.
 */
class PersonPhotoViewModel(private val photos: PersonPhotoRepository) : ViewModel() {
    private val _state = MutableStateFlow(PersonPhotoUiState())
    val state: StateFlow<PersonPhotoUiState> = _state.asStateFlow()

    private var personId: Long? = null
    private var picked: ByteArray? = null
    private var reading: Job? = null

    /**
     * Points the model at a person. A pick can arrive before this (a result held across a
     * recreation is handed over as the page composes), so nothing here clears one.
     */
    fun open(personId: Long) {
        this.personId = personId
    }

    /** The first of [picks] (the picker gives one): reads it and opens the crop on its preview. */
    fun onPicked(picks: PickedPhotos) {
        val source = picks.firstOrNull() ?: return
        if (_state.value.stage != Stage.None) return
        _state.update { PersonPhotoUiState(stage = Stage.Reading) }
        reading = viewModelScope.launch {
            val bytes = try {
                source()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // A blocking read can still fail after Back cancelled it: another pick may be open by then.
                ensureActive()
                _state.update { PersonPhotoUiState(message = InputProblem.PHOTO_CANT_ADD.text()) }
                return@launch
            }
            val preview = photos.preview(bytes)
            ensureActive()
            when (preview) {
                is DataResult.Success -> {
                    picked = bytes
                    _state.update { PersonPhotoUiState(stage = Stage.Cropping(preview.data)) }
                }

                is DataResult.Error -> _state.update {
                    PersonPhotoUiState(message = preview.throwable.refusalText(InputProblem.PHOTO_CANT_ADD.text()))
                }

                DataResult.Loading -> Unit
            }
        }
    }

    /** Stores [crop] of the picked photo as the person's photo. Once at a time. */
    fun save(crop: SquareCrop) {
        val stage = _state.value.stage as? Stage.Cropping ?: return
        val bytes = picked ?: return
        val id = personId ?: return
        if (stage.saving) return
        _state.update { it.copy(stage = stage.copy(saving = true), message = null) }
        viewModelScope.launch {
            when (val result = photos.set(id, bytes, crop)) {
                is DataResult.Success -> {
                    picked = null
                    _state.update { PersonPhotoUiState() }
                }

                is DataResult.Error -> _state.update {
                    it.copy(
                        stage = stage.copy(saving = false),
                        message = result.throwable.refusalText(uiText(Res.string.photo_could_not_save)),
                    )
                }

                DataResult.Loading -> Unit
            }
        }
    }

    /** Leaves without saving, except while a save runs. */
    fun cancel() {
        when (val stage = _state.value.stage) {
            Stage.None -> Unit

            Stage.Reading -> {
                reading?.cancel()
                _state.update { PersonPhotoUiState() }
            }

            is Stage.Cropping -> if (!stage.saving) {
                picked = null
                _state.update { PersonPhotoUiState() }
            }
        }
    }

    /** Removes the person's photo (the page asked first). */
    fun remove() {
        val id = personId ?: return
        viewModelScope.launch {
            val result = photos.remove(id)
            if (result is DataResult.Error) {
                _state.update { it.copy(message = result.throwable.refusalText(uiText(Res.string.photo_could_not_remove))) }
            }
        }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }
}
