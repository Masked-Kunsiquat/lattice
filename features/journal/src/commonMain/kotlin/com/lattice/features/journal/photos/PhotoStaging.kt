package com.lattice.features.journal.photos

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.ui.text.UiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The photos a form holds, in order. */
internal data class DraftPhotos(
    val refs: List<PhotoRef> = emptyList(),
    /** Picked photos are being read and stored. */
    val adding: Boolean = false,
    /** Photos staged before a recreation are being checked and put back. */
    val restoring: Boolean = false,
)

/** The form whose photos a [PhotoStaging] keeps: it holds them in its own state, so its screen sees one state. */
internal interface PhotoForm {
    val draftPhotos: DraftPhotos

    /** Photos can be added or removed: the form is read, and no save runs, is being checked, or is done. */
    val photosEditable: Boolean

    /** A save runs or is done: photos picked now are refused instead of waiting. */
    val photosRefused: Boolean

    fun changePhotos(change: (DraftPhotos) -> DraftPhotos)

    fun showPhotoError(error: UiText?)
}

/**
 * A form's photos on their way into its draft. Picked photos are stored one batch at a time, in the
 * order picked; those that arrive before the draft is complete, or while a batch is stored, wait their
 * turn. The list is kept in the saved state (names and sizes, never bytes), so it survives a recreation.
 */
internal class PhotoStaging(
    private val store: PhotoStore,
    private val savedState: SavedStateHandle,
    private val scope: CoroutineScope,
    private val form: PhotoForm,
) {
    private val queue = mutableListOf<suspend () -> ByteArray>()

    /** A new form: puts back what was staged before a recreation, then takes the photos that waited. */
    fun restore() {
        val saved = savedState.get<List<String>>(STAGED_PHOTOS_KEY)
        if (saved == null) {
            stageQueued()
            return
        }
        form.changePhotos { it.copy(restoring = true) }
        scope.launch {
            try {
                val staged = restoreStaged(saved, store) ?: return@launch
                form.changePhotos { it.copy(refs = it.refs.mergeRestored(staged)) }
                // Saved again, so a second recreation keeps the merged list.
                keep()
            } finally {
                form.changePhotos { it.copy(restoring = false) }
            }
            stageQueued()
        }
    }

    /**
     * An edit: the photos staged before a recreation, which win over the entry's [own] (they hold the
     * owner's unsaved changes), or else [own]. The entry's own are kept whatever the store says.
     */
    suspend fun restoredOr(own: List<PhotoRef>): List<PhotoRef> =
        restoreStaged(savedState.get<List<String>>(STAGED_PHOTOS_KEY), store, kept = own.mapTo(HashSet()) { it.fileName }) ?: own

    /** Stores each picked photo and appends it. A refused or unreadable one shows [PHOTO_ADD_ERROR]; the rest still go in. During a save none are added. */
    fun add(sources: List<suspend () -> ByteArray>) {
        if (sources.isEmpty()) return
        if (form.photosRefused) {
            form.showPhotoError(PHOTO_SAVING_ERROR)
            return
        }
        queue += sources
        stageQueued()
    }

    /** Takes the photos that waited, if the form can hold them now. Call it whenever the form becomes editable. */
    fun stageQueued() {
        val photos = form.draftPhotos
        if (queue.isEmpty() || !form.photosEditable || photos.restoring || photos.adding) return
        val sources = queue.toList()
        queue.clear()
        form.changePhotos { it.copy(adding = true) }
        form.showPhotoError(null)
        scope.launch {
            val batch = try {
                stagePhotos(sources, store)
            } catch (e: Throwable) {
                form.changePhotos { it.copy(adding = false) }
                throw e
            }
            form.changePhotos { it.copy(refs = it.refs + batch.added, adding = false) }
            form.showPhotoError(if (batch.refused) PHOTO_ADD_ERROR else null)
            keep()
            stageQueued()
        }
    }

    /** Drops the photo from the draft only: a saved photo's file goes when the entry is saved, a new one's in the start-up sweep. */
    fun remove(fileName: String) {
        if (!form.photosEditable) return
        form.changePhotos { p -> p.copy(refs = p.refs.filterNot { it.fileName == fileName }) }
        keep()
    }

    private fun keep() {
        savedState[STAGED_PHOTOS_KEY] = form.draftPhotos.refs.toSaved()
    }
}
