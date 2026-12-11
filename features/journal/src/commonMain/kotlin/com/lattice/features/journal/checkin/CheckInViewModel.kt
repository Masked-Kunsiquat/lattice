package com.lattice.features.journal.checkin

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.util.DataResult
import com.lattice.features.journal.photos.PHOTO_ADD_ERROR
import com.lattice.features.journal.photos.PHOTO_SAVING_ERROR
import com.lattice.features.journal.photos.STAGED_PHOTOS_KEY
import com.lattice.features.journal.photos.mergeRestored
import com.lattice.features.journal.photos.restoreStaged
import com.lattice.features.journal.photos.stagePhotos
import com.lattice.features.journal.photos.toSaved
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the user has entered so far; the screen state is this joined with the board and people. */
private data class Form(
    val face: Face? = null,
    val energy: EnergyStep? = null,
    /** trackerId to tap value (toggle: null, count: the count, value: the number). Insertion-ordered. */
    val taps: Map<Long, Double?> = emptyMap(),
    /** personId to contact mode, insertion-ordered. */
    val with: Map<Long, ContactMode?> = emptyMap(),
    val note: String = "",
    val photos: List<PhotoRef> = emptyList(),
    val addingPhotos: Boolean = false,
    /** True while photos staged before a recreation are being checked and put back. */
    val restoringPhotos: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
) {
    val canSave: Boolean get() = face != null && !saving && !saved && !addingPhotos && !restoringPhotos
}

private const val RECENT_PEOPLE = 8

class CheckInViewModel(
    private val journal: JournalRepository,
    trackers: TrackerRepository,
    people: PeopleRepository,
    private val photoStore: PhotoStore,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    private val form = MutableStateFlow(Form())

    /** Picks waiting for the restore or for the batch before them. */
    private val queuedPhotos = mutableListOf<suspend () -> ByteArray>()

    init {
        // After a recreation, the photos staged so far come back from the saved state.
        val saved = savedState.get<List<String>>(STAGED_PHOTOS_KEY)
        if (saved != null) {
            form.update { it.copy(restoringPhotos = true) }
            viewModelScope.launch {
                try {
                    val staged = restoreStaged(saved, photoStore) ?: return@launch
                    form.update { it.copy(photos = it.photos.mergeRestored(staged)) }
                    // Saved again, like the editor: a second recreation keeps the merged list.
                    savedState[STAGED_PHOTOS_KEY] = form.value.photos.toSaved()
                } finally {
                    form.update { it.copy(restoringPhotos = false) }
                }
                stageQueuedPhotos()
            }
        }
    }
    private val boardKinds = MutableStateFlow<Map<Long, TrackerKind>>(emptyMap())

    val state: StateFlow<CheckInUiState> = combine(
        form,
        trackers.board(),
        people.people(),
    ) { f, board, everyone ->
        boardKinds.value = board.associate { it.id to it.kind }
        val all = everyone.filter { !it.archived }.map {
            PersonChip(it.id, it.displayName, it.id in f.with, f.with[it.id])
        }
        val recent = all.take(RECENT_PEOPLE)
        CheckInUiState(
            face = f.face,
            energy = f.energy,
            board = board.map { t ->
                val tap = f.taps.containsKey(t.id)
                val v = f.taps[t.id]
                BoardTracker(
                    id = t.id,
                    emoji = t.emoji,
                    label = t.label,
                    kind = t.kind,
                    unit = t.unit,
                    active = tap,
                    count = if (t.kind == TrackerKind.COUNT && v != null) v.toInt() else 0,
                    value = if (t.kind == TrackerKind.VALUE) v else null,
                )
            },
            people = recent + all.drop(RECENT_PEOPLE).filter { it.selected },
            allPeople = all,
            note = f.note,
            photos = f.photos,
            addingPhotos = f.addingPhotos || f.restoringPhotos,
            photosEditable = !f.saving && !f.saved,
            canSave = f.canSave,
            saved = f.saved,
            error = f.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CheckInUiState())

    fun selectFace(face: Face) = form.update { it.copy(face = face) }

    /** Selecting the current step again clears it, so energy stays optional. */
    fun selectEnergy(step: EnergyStep?) = form.update { it.copy(energy = step) }

    /**
     * Toggle: flips on and off. Count: adds 1. Value: no-op (use [setTrackerValue]).
     */
    fun tapTracker(id: Long) {
        when (boardKinds.value[id]) {
            TrackerKind.TOGGLE -> form.update { f ->
                f.copy(taps = if (id in f.taps) f.taps - id else f.taps + (id to null))
            }
            TrackerKind.COUNT -> form.update { f ->
                f.copy(taps = f.taps + (id to ((f.taps[id] ?: 0.0) + 1.0)))
            }
            TrackerKind.VALUE, null -> Unit
        }
    }

    /** Drops this tracker's tap (the count's long-press reset). */
    fun resetTracker(id: Long) = form.update { it.copy(taps = it.taps - id) }

    /** Sets a value tracker's number; null removes the tap. */
    fun setTrackerValue(id: Long, value: Double?) = form.update { f ->
        f.copy(taps = if (value == null) f.taps - id else f.taps + (id to value))
    }

    fun toggleWith(personId: Long) = form.update { f ->
        f.copy(with = if (personId in f.with) f.with - personId else f.with + (personId to null))
    }

    fun setMode(personId: Long, mode: ContactMode?) = form.update { f ->
        if (personId in f.with) f.copy(with = f.with + (personId to mode)) else f
    }

    fun setNote(note: String) = form.update { it.copy(note = note) }

    /**
     * Stores each picked photo and appends it to the draft, in the order picked. Picks that arrive
     * during the restore, or while a batch is stored, wait their turn. A refused or unreadable one
     * shows [PHOTO_ADD_ERROR]; the rest still go in. During a save none are added.
     */
    fun addPhotos(sources: List<suspend () -> ByteArray>) {
        if (sources.isEmpty()) return
        val f = form.value
        if (f.saving || f.saved) {
            form.update { it.copy(error = PHOTO_SAVING_ERROR) }
            return
        }
        queuedPhotos += sources
        stageQueuedPhotos()
    }

    private fun stageQueuedPhotos() {
        val f = form.value
        if (queuedPhotos.isEmpty() || f.saving || f.saved || f.restoringPhotos || f.addingPhotos) return
        val sources = queuedPhotos.toList()
        queuedPhotos.clear()
        form.update { it.copy(addingPhotos = true, error = null) }
        viewModelScope.launch {
            val batch = try {
                stagePhotos(sources, photoStore)
            } catch (e: Throwable) {
                form.update { it.copy(addingPhotos = false) }
                throw e
            }
            form.update {
                it.copy(
                    photos = it.photos + batch.added,
                    addingPhotos = false,
                    error = if (batch.refused) PHOTO_ADD_ERROR else null,
                )
            }
            savedState[STAGED_PHOTOS_KEY] = form.value.photos.toSaved()
            stageQueuedPhotos()
        }
    }

    /** Drops the photo from the draft; its file is left for the start-up sweep. Ignored during a save. */
    fun removePhoto(fileName: String) {
        if (form.value.saving || form.value.saved) return
        form.update { f -> f.copy(photos = f.photos.filterNot { it.fileName == fileName }) }
        savedState[STAGED_PHOTOS_KEY] = form.value.photos.toSaved()
    }

    fun save() {
        val f = form.value
        val face = f.face ?: return
        if (!f.canSave) return
        form.update { it.copy(saving = true, error = null) }
        val draft = CheckInDraft(
            mood = Mood(face.valence, f.energy?.energy),
            taps = f.taps.map { (id, v) -> TrackerTap(id, v) },
            with = f.with.map { (id, mode) -> WithPerson(id, mode) },
            note = f.note.trim(),
            photos = f.photos,
        )
        viewModelScope.launch {
            val result = journal.saveCheckIn(draft)
            form.update {
                when (result) {
                    is DataResult.Success -> it.copy(saving = false, saved = true)
                    else -> it.copy(saving = false, error = "Couldn't save. Please try again.")
                }
            }
        }
    }
}
