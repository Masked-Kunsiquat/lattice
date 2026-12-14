package com.lattice.features.journal.checkin

import kotlin.time.Instant
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.time.AppClock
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.lattice.features.journal.entry.DRAFT_TEXT_CAP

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

/** When a save started (epoch ms), while it runs. */
private const val CHECKIN_SAVING_KEY = "checkin_saving"

/** The `SavedStateHandle` key of the check-in's unsaved form. */
private const val CHECKIN_DRAFT_KEY = "checkin_draft"

/** [Form]'s fields the owner entered, as kept in the saved state across a background kill. Enums by name. */
@Serializable
private data class SavedForm(
    val face: String? = null,
    val energy: String? = null,
    val taps: List<SavedTap> = emptyList(),
    val with: List<SavedWith> = emptyList(),
    val note: String = "",
)

@Serializable private data class SavedTap(val trackerId: Long, val value: Double?)

@Serializable private data class SavedWith(val personId: Long, val mode: String?)

private fun Form.isEmpty() = face == null && energy == null && taps.isEmpty() && with.isEmpty() && note.isEmpty()

private fun Form.toSavedForm() = SavedForm(
    face = face?.name,
    energy = energy?.name,
    taps = taps.map { (id, v) -> SavedTap(id, v) },
    with = with.map { (id, mode) -> SavedWith(id, mode?.name) },
    note = note,
)

/** Null for a missing or unreadable draft; an unknown enum name restores as null (or drops its person's mode). */
private fun readSavedForm(saved: String?): Form? {
    val d = saved?.let { runCatching { Json.decodeFromString(SavedForm.serializer(), it) }.getOrNull() } ?: return null
    return Form(
        face = Face.entries.firstOrNull { it.name == d.face },
        energy = EnergyStep.entries.firstOrNull { it.name == d.energy },
        taps = d.taps.associate { it.trackerId to it.value },
        with = d.with.associate { w -> w.personId to ContactMode.entries.firstOrNull { it.name == w.mode } },
        note = d.note,
    )
}

class CheckInViewModel(
    private val journal: JournalRepository,
    trackers: TrackerRepository,
    people: PeopleRepository,
    private val photoStore: PhotoStore,
    private val savedState: SavedStateHandle,
    private val clock: AppClock,
) : ViewModel() {

    private val form = MutableStateFlow(Form())

    /** Picks waiting for the restore or for the batch before them. */
    private val queuedPhotos = mutableListOf<suspend () -> ByteArray>()

    init {
        // A form kept from before a background kill comes back first, then is mirrored on every change.
        val kept = readSavedForm(savedState[CHECKIN_DRAFT_KEY])
        if (kept != null) form.value = kept
        settleInterruptedSave(kept)
        viewModelScope.launch {
            // Only the saved fields: photo, error and saving flags don't re-encode the draft.
            form.map { f -> if (f.saved || f.isEmpty()) null else f.toSavedForm() }
                .distinctUntilChanged()
                .collect { saved ->
                    if (saved == null) {
                        savedState.remove<String>(CHECKIN_DRAFT_KEY)
                        return@collect
                    }
                    val encoded = Json.encodeToString(SavedForm.serializer(), saved)
                    // Over the cap the last form that fit stays: a kill then loses only the newest text.
                    if (encoded.length <= DRAFT_TEXT_CAP) savedState[CHECKIN_DRAFT_KEY] = encoded
                }
        }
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
        // Today as of opening the screen: a check-in is saved at "now", which is this day.
        journal.trackerDay(clock.today()),
    ) { f, board, everyone, today ->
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
            earlierToday = board.mapNotNull { t ->
                val day = today[t.id] ?: return@mapNotNull null
                val amount = when (t.kind) {
                    TrackerKind.COUNT -> day.total
                    TrackerKind.VALUE -> day.last
                    TrackerKind.TOGGLE -> null
                }
                EarlierTracker(t.id, t.emoji, t.label, t.kind, t.unit, amount)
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

    /**
     * A form restored with the save marker was saved, or was being saved, when Android kept the
     * state: if the check-in is in the database, the save went through and the form is done (a
     * second save would add a duplicate). Save stays off while this is checked.
     */
    private fun settleInterruptedSave(kept: Form?) {
        val startedMs = savedState.get<Long>(CHECKIN_SAVING_KEY) ?: return
        val face = kept?.face
        if (face == null) {
            savedState.remove<Long>(CHECKIN_SAVING_KEY)
            return
        }
        form.update { it.copy(saving = true) }
        viewModelScope.launch {
            val found = journal.findSaved(Instant.fromEpochMilliseconds(startedMs), EntryKind.CHECKIN, kept.note.trim(), face.valence, null)
            savedState.remove<Long>(CHECKIN_SAVING_KEY)
            form.update { it.copy(saving = false, saved = found is DataResult.Success && found.data != null) }
        }
    }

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

    /** Sets a value tracker's number; null removes the tap. A value that isn't finite ("1e309" parses as infinity) counts as no value: JSON and the backup can't hold it. */
    fun setTrackerValue(id: Long, value: Double?) = form.update { f ->
        val kept = value?.takeIf { it.isFinite() }
        f.copy(taps = if (kept == null) f.taps - id else f.taps + (id to kept))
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
        // Kept until the save ends: if Android keeps the saved state before then and the process
        // dies, the restored form knows a save may have gone through (see settleInterruptedSave).
        savedState[CHECKIN_SAVING_KEY] = clock.now().toEpochMilliseconds()
        val draft = CheckInDraft(
            mood = Mood(face.valence, f.energy?.energy),
            taps = f.taps.map { (id, v) -> TrackerTap(id, v) },
            with = f.with.map { (id, mode) -> WithPerson(id, mode) },
            note = f.note.trim(),
            photos = f.photos,
        )
        viewModelScope.launch {
            val result = journal.saveCheckIn(draft)
            savedState.remove<Long>(CHECKIN_SAVING_KEY)
            form.update {
                when (result) {
                    is DataResult.Success -> it.copy(saving = false, saved = true)
                    else -> it.copy(saving = false, error = "Couldn't save. Please try again.")
                }
            }
        }
    }
}
