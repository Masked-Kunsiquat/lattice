package com.lattice.features.journal.checkin

import com.lattice.core.ui.components.MomentUi
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.timeline.untilDayCheck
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
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.photos.PHOTO_ADD_ERROR
import com.lattice.features.journal.photos.PHOTO_SAVING_ERROR
import com.lattice.features.journal.photos.STAGED_PHOTOS_KEY
import com.lattice.features.journal.photos.mergeRestored
import com.lattice.features.journal.photos.restoreStaged
import com.lattice.features.journal.photos.stagePhotos
import com.lattice.features.journal.photos.toSaved
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.lattice.features.journal.entry.DRAFT_TEXT_CAP
import com.lattice.features.journal.entry.SETTLE_ERROR
import com.lattice.features.journal.entry.SaveMarker
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_could_not_save
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.delay

/** What the user has entered so far; the screen state is this joined with the board and people. */
private data class Form(
    val face: Face? = null,
    val energy: EnergyStep? = null,
    /** trackerId to tap value (toggle: null, count: the count, value: the number). Insertion-ordered. */
    val taps: Map<Long, Double?> = emptyMap(),
    /** personId to contact mode, insertion-ordered. */
    val with: Map<Long, ContactMode?> = emptyMap(),
    /** People picked through search or seeded, kept on the chips when unmarked; not content. */
    val picked: Set<Long> = emptySet(),
    val note: String = "",
    val photos: List<PhotoRef> = emptyList(),
    val addingPhotos: Boolean = false,
    /** True while photos staged before a recreation are being checked and put back. */
    val restoringPhotos: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    /** The save moment (#125), set with [saved] by this form's own save; never after a restored one. */
    val moment: MomentUi? = null,
    /** True from restoring a save marker until its lookup succeeds: the form can't be edited meanwhile. */
    val settling: Boolean = false,
    /** The person this check-in was opened with already marked (not part of [SavedForm]: the seed is kept on its own). */
    val seededWith: Long? = null,
    val error: UiText? = null,
) {
    /** A failed restore check can always be retried; otherwise a new check-in needs a face. */
    val canSave: Boolean get() = !saving && (settling || (face != null && !saved && !addingPhotos && !restoringPhotos))
}

private const val RECENT_PEOPLE = 3

/** The check-in's [SaveMarker], from a save's start until the form closes or the save fails. */
private const val CHECKIN_SAVING_KEY = "checkin_saving"

/** The `SavedStateHandle` key of the check-in's unsaved form. */
private const val CHECKIN_DRAFT_KEY = "checkin_draft"

/** The `SavedStateHandle` key of the person a check-in was seeded with: the seed is taken once, even if unmarked. */
private const val CHECKIN_SEEDED_WITH_KEY = "checkin_seeded_with"

/** Stored under [CHECKIN_SEEDED_WITH_KEY] when the seed was taken but a restored form won: no person was marked. */
private const val SEED_NOT_APPLIED = 0L

/** [Form]'s fields the owner entered, as kept in the saved state across a background kill. Enums by name. */
@Serializable
private data class SavedForm(
    val face: String? = null,
    val energy: String? = null,
    val taps: List<SavedTap> = emptyList(),
    val with: List<SavedWith> = emptyList(),
    /** Absent from a draft written before #160, so it decodes as empty. */
    val picked: List<Long> = emptyList(),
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
    picked = picked.toList(),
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
        picked = d.picked.toSet(),
        note = d.note,
    )
}

class CheckInViewModel(
    private val journal: JournalRepository,
    trackers: TrackerRepository,
    private val people: PeopleRepository,
    private val photoStore: PhotoStore,
    private val savedState: SavedStateHandle,
    private val clock: AppClock,
    private val moments: SaveMoments,
) : ViewModel() {

    private val form = MutableStateFlow(Form())

    /** Picks waiting for the restore or for the batch before them. */
    private val queuedPhotos = mutableListOf<suspend () -> ByteArray>()

    init {
        // A form kept from before a background kill comes back first, then is mirrored on every change.
        val kept = readSavedForm(savedState[CHECKIN_DRAFT_KEY])
        if (kept != null) form.value = kept
        savedState.get<Long>(CHECKIN_SEEDED_WITH_KEY)?.takeIf { it != SEED_NOT_APPLIED }?.let { seeded -> form.update { it.copy(seededWith = seeded) } }
        settleInterruptedSave()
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

    /** Bumped when the screen resumes, so the day is read again (and the midnight wait restarts). */
    private val dayCheck = MutableStateFlow(0)

    /** A restored marker whose lookup failed: Save looks again instead of saving. */
    private var unsettled: SaveMarker? = null

    /**
     * Today's date: read again on resume ([refreshDay]) and, while the state is collected (the
     * screen is open), at each midnight and at least every minute, so the line follows the day a
     * check-in would be saved on.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val days = dayCheck.transformLatest {
        while (true) {
            emit(clock.today())
            // Until midnight, at most a minute (a clock or zone change shows), at least 50 ms (no spin).
            delay(untilDayCheck(clock.now(), clock.timeZone()))
        }
    }

    /** Today's earlier tracker events; the day is also read again on every form change. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val today = combine(form, days) { _, _ -> clock.today() }
        .distinctUntilChanged()
        .flatMapLatest { journal.trackerDay(it) }

    val state: StateFlow<CheckInUiState> = combine(
        form,
        trackers.board(),
        people.people(),
        today,
    ) { f, board, everyone, today ->
        boardKinds.value = board.associate { it.id to it.kind }
        val available = everyone.filter { !it.archived }
        val all = available.map {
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
                    // The day so far: earlier events plus this check-in's taps (which are saved on their own).
                    TrackerKind.COUNT -> day.total + (f.taps[t.id] ?: 0.0)
                    TrackerKind.VALUE -> day.last
                    TrackerKind.TOGGLE -> null
                }
                EarlierTracker(t.id, t.emoji, t.label, t.kind, t.unit, amount)
            },
            people = recent + all.drop(RECENT_PEOPLE).filter { it.selected || it.id in f.picked },
            seededWith = f.seededWith,
            searchablePeople = available,
            note = f.note,
            photos = f.photos,
            addingPhotos = f.addingPhotos || f.restoringPhotos,
            photosEditable = !f.saving && !f.saved && !f.settling,
            canSave = f.canSave,
            saved = f.saved,
            moment = f.moment,
            error = f.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CheckInUiState())

    /** Reads today's date again (the screen calls it on resume): the day may have changed. */
    fun refreshDay() = dayCheck.update { it + 1 }

    /** The display-only time shown in the check-in header, in the app's current time zone. */
    fun localNow(): LocalDateTime = clock.now().toLocalDateTime(clock.timeZone())

    /**
     * A check-in restored with a save marker was saved, or was being saved, when Android kept the
     * state: if that check-in is in the database, the save went through and the form is done (a
     * second save would add a duplicate). The form is locked while this is checked; a failed
     * check keeps it locked and Save checks again.
     */
    private fun settleInterruptedSave() {
        // The marker alone identifies the save: the form may be gone (cleared by the save) or older.
        val marker = SaveMarker.decode(savedState[CHECKIN_SAVING_KEY])
        if (marker == null) {
            savedState.remove<String>(CHECKIN_SAVING_KEY)
            return
        }
        lookUpSave(marker)
    }

    private fun lookUpSave(marker: SaveMarker) {
        unsettled = null
        form.update { it.copy(saving = true, settling = true, error = null) }
        viewModelScope.launch {
            val found = journal.findSaved(marker.since, EntryKind.CHECKIN, marker.textHash, marker.valence, null)
            if (found !is DataResult.Success) {
                unsettled = marker
                form.update { it.copy(saving = false, error = SETTLE_ERROR) }
                return@launch
            }
            // Found: the marker stays until the screen closes. Not found: the save never landed.
            if (found.data == null) savedState.remove<String>(CHECKIN_SAVING_KEY)
            form.update { it.copy(saving = false, settling = false, saved = found.data != null) }
        }
    }

    /** Applies a form change, unless a save runs or a restored save is still being checked. */
    private fun edit(change: (Form) -> Form) = form.update { if (it.settling || it.saving) it else change(it) }

    fun selectFace(face: Face) = edit { it.copy(face = face) }

    /** Selecting the current step again clears it, so energy stays optional. */
    fun selectEnergy(step: EnergyStep?) = edit { it.copy(energy = step) }

    /**
     * Toggle: flips on and off. Count: adds 1. Value: no-op (use [setTrackerValue]).
     */
    fun tapTracker(id: Long) {
        when (boardKinds.value[id]) {
            TrackerKind.TOGGLE -> edit { f ->
                f.copy(taps = if (id in f.taps) f.taps - id else f.taps + (id to null))
            }
            TrackerKind.COUNT -> edit { f ->
                f.copy(taps = f.taps + (id to ((f.taps[id] ?: 0.0) + 1.0)))
            }
            TrackerKind.VALUE, null -> Unit
        }
    }

    /** Drops this tracker's tap (the count's long-press reset). */
    fun resetTracker(id: Long) = edit { it.copy(taps = it.taps - id) }

    /** Sets a value tracker's number; null removes the tap. A value that isn't finite ("1e309" parses as infinity) counts as no value: JSON and the backup can't hold it. */
    fun setTrackerValue(id: Long, value: Double?) = edit { f ->
        val kept = value?.takeIf { it.isFinite() }
        f.copy(taps = if (kept == null) f.taps - id else f.taps + (id to kept))
    }

    /**
     * Marks [personId] "with" on a form that is still empty, once (a restored draft wins, and a seed
     * already taken is not taken again after the owner unmarked it and the process was killed). It
     * only marks a chip: nothing is written until the owner saves.
     */
    fun seedWith(personId: Long) {
        if (savedState.contains(CHECKIN_SEEDED_WITH_KEY)) return
        val f = form.value
        // A restored form wins: the seed is still taken (never applied later), but no mark is exempt from the discard prompt.
        val applies = f.isEmpty() && !f.settling && !f.saving
        savedState[CHECKIN_SEEDED_WITH_KEY] = if (applies) personId else SEED_NOT_APPLIED
        if (applies) form.update { it.copy(seededWith = personId, with = mapOf(personId to null), picked = setOf(personId)) }
    }

    fun toggleWith(personId: Long) = edit { f ->
        f.copy(with = if (personId in f.with) f.with - personId else f.with + (personId to null))
    }

    /**
     * The "Someone else" search's pick: marks [personId] "with" if not yet marked (an existing mark and
     * its mode stay) and keeps them on the chips for this check-in even if unmarked later.
     */
    fun pickPerson(personId: Long) = edit { f ->
        f.copy(with = if (personId in f.with) f.with else f.with + (personId to null), picked = f.picked + personId)
    }

    fun setMode(personId: Long, mode: ContactMode?) = edit { f ->
        if (personId in f.with) f.copy(with = f.with + (personId to mode)) else f
    }

    fun setNote(note: String) = edit { it.copy(note = note) }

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
        if (!f.canSave) return
        if (f.settling) {
            unsettled?.let(::lookUpSave)
            return
        }
        val face = f.face ?: return
        form.update { it.copy(saving = true, error = null) }
        val note = f.note.trim()
        // Kept until the form closes: if Android keeps the saved state meanwhile and the process
        // dies, the restored form can find what this save wrote (see settleInterruptedSave).
        val startedAt = clock.now()
        savedState[CHECKIN_SAVING_KEY] =
            SaveMarker(startedAt.toEpochMilliseconds(), note.hashCode(), face.valence, null).encode()
        viewModelScope.launch {
            // Someone deleted or archived since they were marked (People opens above the check-in) has no
            // chip left to unmark: they're left out, or the contact row would break its foreign key. The
            // list is read now, not taken from the screen's state, which may be stale after a stop.
            val live = livePeopleIds()
            val draft = CheckInDraft(
                mood = Mood(face.valence, f.energy?.energy),
                taps = f.taps.map { (id, v) -> TrackerTap(id, v) },
                with = f.with.filterKeys { id -> live?.contains(id) ?: true }.map { (id, mode) -> WithPerson(id, mode) },
                note = note,
                photos = f.photos,
            )
            val result = journal.saveCheckIn(draft)
            if (result !is DataResult.Success) savedState.remove<String>(CHECKIN_SAVING_KEY)
            // The moment is read after the save is confirmed; its read never blocks the close.
            val moment = (result as? DataResult.Success)?.let { moments.build(it.data, face, f.photos.firstOrNull(), startedAt) }
            form.update {
                when (result) {
                    is DataResult.Success -> it.copy(saving = false, saved = true, moment = moment)
                    else -> it.copy(saving = false, error = uiText(Res.string.message_could_not_save))
                }
            }
        }
    }

    /** The people who can be "with" right now (not deleted or archived); null if the list can't be read (the save then decides). */
    private suspend fun livePeopleIds(): Set<Long>? = try {
        people.people().first().filter { !it.archived }.mapTo(HashSet()) { it.id }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The day the save moment names its entry against. */
    fun today(): LocalDate = moments.today()

    /** The moment's "Remind me"; it finishes even as the form closes. */
    fun remindMe() {
        val moment = form.value.moment ?: return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { moments.remindMe(moment) }
    }

    /** The moment's "Not now" (or Back while it asks). */
    fun notNow() {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { moments.notNow() }
    }
}
