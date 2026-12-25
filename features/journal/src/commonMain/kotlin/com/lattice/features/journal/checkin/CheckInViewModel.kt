package com.lattice.features.journal.checkin

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.TrackerUse
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.untilDayCheck
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.components.MomentUi
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.entry.DRAFT_TEXT_CAP
import com.lattice.features.journal.entry.SETTLE_ERROR
import com.lattice.features.journal.entry.SaveMarker
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.photos.PHOTO_ADD_ERROR
import com.lattice.features.journal.photos.PHOTO_SAVING_ERROR
import com.lattice.features.journal.photos.STAGED_PHOTOS_KEY
import com.lattice.features.journal.photos.mergeRestored
import com.lattice.features.journal.photos.restoreStaged
import com.lattice.features.journal.photos.stagePhotos
import com.lattice.features.journal.photos.toSaved
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_could_not_delete
import com.lattice.features.journal.resources.message_could_not_save
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the user has entered so far; the screen state is this joined with the board and people. */
private data class Form(
    val face: Face? = null,
    val energy: EnergyStep? = null,
    /** trackerId to tap value (toggle: null, count: the count, value: the number). Insertion-ordered. */
    val taps: Map<Long, Double?> = emptyMap(),
    /** personId to contact mode, insertion-ordered. */
    val with: Map<Long, ContactMode?> = emptyMap(),
    /** People picked in the people picker or seeded, kept on the chips when unmarked; not content. */
    val picked: Set<Long> = emptySet(),
    val note: String = "",
    /** When the check-in happened: null follows the clock (a new check-in left alone saves at save time). */
    val occurredAt: Instant? = null,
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
    /** An edit's check-in as it was read (#162); null for a new check-in and until the read is done. */
    val loaded: Loaded? = null,
    /** The edited check-in was deleted from this form. */
    val deleted: Boolean = false,
    /** The edited check-in no longer exists. */
    val notFound: Boolean = false,
    val error: UiText? = null,
) {
    /** A failed restore check can always be retried; otherwise a check-in needs a face (an edit gets it from its read). */
    val canSave: Boolean get() = !saving && (settling || (face != null && !saved && !deleted && !addingPhotos && !restoringPhotos))

    /** An edit whose form differs from what was read (or that is still adding photos): leaving asks first. */
    val changed: Boolean
        get() = loaded != null && (
            addingPhotos || face != loaded.face || energy != loaded.energy || taps != loaded.taps || with != loaded.with ||
                note != loaded.note || occurredAt != loaded.occurredAt || photos.map { it.fileName } != loaded.photos.map { it.fileName }
            )
}

/**
 * An edited check-in as read from the database, in the form's terms: what [Form.changed] compares
 * against, and what the form must not lose ([mood] exactly as stored, the off-board trackers it tapped,
 * the archived people it was with).
 */
private data class Loaded(
    val mood: Mood?,
    val face: Face?,
    val energy: EnergyStep?,
    val taps: Map<Long, Double?>,
    val with: Map<Long, ContactMode?>,
    val note: String,
    val photos: List<PhotoRef>,
    val occurredAt: Instant,
)

/**
 * The entry's own taps (never those from its text) as the form's one tap per tracker: a count adds
 * them (no value counts 1), a toggle is one tap, a value tracker takes the last value given.
 */
private fun formTaps(uses: List<TrackerUse>, kinds: Map<Long, TrackerKind>): Map<Long, Double?> =
    uses.filter { it.source == EventSource.TAP }.groupBy { it.trackerId }.mapValues { (id, events) ->
        when (kinds[id]) {
            TrackerKind.COUNT -> events.sumOf { it.value ?: 1.0 }
            TrackerKind.TOGGLE -> null
            TrackerKind.VALUE, null -> events.lastOrNull { it.value != null }?.value
        }
    }

private const val RECENT_PEOPLE = 3

/** The check-in's [SaveMarker], from a save's start until the form closes or the save fails. */
private const val CHECKIN_SAVING_KEY = "checkin_saving"

/**
 * The route's argument (`CheckInDestination.entryId`), which Navigation puts in the `SavedStateHandle`
 * under its name: with it the form edits that check-in (#162).
 */
internal const val CHECKIN_ENTRY_ARG = "entryId"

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
    /** The chosen time (epoch ms); absent while it follows the clock, and from a draft written before #162. */
    val occurredAtMs: Long? = null,
)

@Serializable private data class SavedTap(val trackerId: Long, val value: Double?)

@Serializable private data class SavedWith(val personId: Long, val mode: String?)

private fun Form.isEmpty() = face == null && energy == null && taps.isEmpty() && with.isEmpty() && note.isEmpty() && occurredAt == null

private fun Form.toSavedForm() = SavedForm(
    face = face?.name,
    energy = energy?.name,
    taps = taps.map { (id, v) -> SavedTap(id, v) },
    with = with.map { (id, mode) -> SavedWith(id, mode?.name) },
    picked = picked.toList(),
    note = note,
    occurredAtMs = occurredAt?.toEpochMilliseconds(),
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
        occurredAt = d.occurredAtMs?.let(Instant::fromEpochMilliseconds),
    )
}

class CheckInViewModel(
    private val journal: JournalRepository,
    private val trackers: TrackerRepository,
    private val people: PeopleRepository,
    private val photoStore: PhotoStore,
    private val savedState: SavedStateHandle,
    private val clock: AppClock,
    private val moments: SaveMoments,
) : ViewModel() {

    private val form = MutableStateFlow(Form())

    /** Picks waiting for the restore or for the batch before them. */
    private val queuedPhotos = mutableListOf<suspend () -> ByteArray>()

    /** The check-in this form edits (#162), from the route; null for a new check-in. */
    private val entryId: Long? = savedState.get<Any?>(CHECKIN_ENTRY_ARG) as? Long

    init {
        // A form kept from before a background kill comes back first, then is mirrored on every change.
        val kept = readSavedForm(savedState[CHECKIN_DRAFT_KEY])
        if (kept != null) form.value = kept
        if (entryId == null) {
            savedState.get<Long>(CHECKIN_SEEDED_WITH_KEY)?.takeIf { it != SEED_NOT_APPLIED }?.let { seeded -> form.update { it.copy(seededWith = seeded) } }
            settleInterruptedSave()
        } else {
            // Repeating an update writes the same values: a restored edit needs no lookup and just unlocks.
            savedState.remove<String>(CHECKIN_SAVING_KEY)
        }
        viewModelScope.launch {
            // Only the saved fields: photo, error and saving flags don't re-encode the draft. An edit keeps
            // a draft only while it differs from what was read, and touches none before the read.
            form.filter { entryId == null || it.loaded != null || it.saved || it.deleted }
                .map { f ->
                    when {
                        f.saved || f.deleted -> null
                        entryId != null -> if (f.changed) f.toSavedForm() else null
                        f.isEmpty() -> null
                        else -> f.toSavedForm()
                    }
                }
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
        if (entryId != null) {
            loadEntry(entryId, restoredDraft = kept != null)
        } else if (saved != null) {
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

    /** Every tracker's kind (off-board and archived too: an edit shows the trackers it tapped). */
    private val trackerKinds = MutableStateFlow<Map<Long, TrackerKind>>(emptyMap())

    /**
     * Reads the edited check-in once into the form (a restored draft wins) with its own photos, or the
     * ones staged before a recreation (the entry's own are kept whatever the store says). The form is
     * locked until then (photos wait as during a restore).
     */
    private fun loadEntry(id: Long, restoredDraft: Boolean) {
        form.update { it.copy(restoringPhotos = true) }
        viewModelScope.launch {
            try {
                val item = journal.item(id).first()
                if (item == null) {
                    form.update { it.copy(notFound = true) }
                    return@launch
                }
                val kinds = trackers.all().first().associate { it.id to it.kind }
                val modes = journal.contactModes(id).first()
                val loaded = Loaded(
                    mood = item.mood,
                    face = item.mood?.let { Face.nearest(it.valence) },
                    energy = item.mood?.energy?.let { EnergyStep.nearest(it) },
                    taps = formTaps(item.trackers, kinds),
                    with = modes,
                    note = item.text,
                    photos = item.photos,
                    occurredAt = item.occurredAt,
                )
                val staged = restoreStaged(
                    savedState.get<List<String>>(STAGED_PHOTOS_KEY),
                    photoStore,
                    kept = item.photos.mapTo(HashSet()) { it.fileName },
                )
                form.update { f ->
                    val base = if (restoredDraft) {
                        f
                    } else {
                        f.copy(
                            face = loaded.face,
                            energy = loaded.energy,
                            taps = loaded.taps,
                            with = loaded.with,
                            note = loaded.note,
                            occurredAt = loaded.occurredAt,
                        )
                    }
                    base.copy(loaded = loaded, photos = staged ?: loaded.photos)
                }
            } finally {
                form.update { it.copy(restoringPhotos = false) }
            }
            // Picks that came in during the read go after the entry's photos.
            stageQueuedPhotos()
        }
    }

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

    /** Today and its earlier tracker events; the day is also read again on every form change. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val today = combine(form, days) { _, _ -> clock.today() }
        .distinctUntilChanged()
        .flatMapLatest { day -> journal.trackerDay(day).map { day to it } }

    val state: StateFlow<CheckInUiState> = combine(
        form,
        trackers.board(),
        trackers.all(),
        people.people(),
        today,
    ) { f, board, allTrackers, everyone, (day, today) ->
        trackerKinds.value = allTrackers.associate { it.id to it.kind }
        val zone = clock.timeZone()
        val available = everyone.filter { !it.archived }
        fun chip(p: PersonSummary) = PersonChip(p.id, p.displayName, p.id in f.with, f.with[p.id])
        val all = available.map(::chip)
        val recent = all.take(RECENT_PEOPLE)
        // An edit shows the archived people it was with (marked or not), so none is lost unseen.
        val archivedWith = everyone.filter { it.archived && f.loaded?.with?.containsKey(it.id) == true }.map(::chip)
        // ...and the trackers it tapped that aren't on the board (archived included), after the board's.
        val boardIds = board.mapTo(HashSet()) { it.id }
        val tapped = f.loaded?.taps?.keys.orEmpty() + f.taps.keys
        val tiles = board + allTrackers.filter { it.id in tapped && it.id !in boardIds }
        val loading = entryId != null && f.loaded == null
        // "Today so far" is for a new check-in on today only.
        val isToday = f.occurredAt == null || f.occurredAt.toLocalDateTime(zone).date == day
        val onToday = entryId == null && isToday
        CheckInUiState(
            face = f.face,
            energy = f.energy,
            board = tiles.map { t ->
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
            earlierToday = if (!onToday) {
                emptyList()
            } else {
                board.mapNotNull { t ->
                    val day = today[t.id] ?: return@mapNotNull null
                    val amount = when (t.kind) {
                        // The day so far: earlier events plus this check-in's taps (which are saved on their own).
                        TrackerKind.COUNT -> day.total + (f.taps[t.id] ?: 0.0)

                        TrackerKind.VALUE -> day.last

                        TrackerKind.TOGGLE -> null
                    }
                    EarlierTracker(t.id, t.emoji, t.label, t.kind, t.unit, amount)
                }
            },
            people = recent + all.drop(RECENT_PEOPLE).filter { it.selected || it.id in f.picked } + archivedWith,
            seededWith = f.seededWith,
            note = f.note,
            photos = f.photos,
            addingPhotos = f.addingPhotos || f.restoringPhotos,
            photosEditable = !f.saving && !f.saved && !f.settling && !f.deleted && !loading,
            canSave = f.canSave,
            saved = f.saved,
            moment = f.moment,
            error = f.error,
            editing = entryId != null,
            changed = f.changed,
            occurredAt = f.occurredAt,
            isToday = isToday,
            zone = zone,
            timeEditable = !f.saving && !f.saved && !f.settling && !f.deleted && !loading,
            deleted = f.deleted,
            notFound = f.notFound,
        )
        // The clock's zone from the start: the date and time chips are live before the first emission,
        // and a time picked then must be read in the device's zone, not the state's default (CodeRabbit, #181).
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CheckInUiState(zone = clock.timeZone()))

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
            val found = journal.findSaved(marker.since, EntryKind.CHECKIN, marker.textHash, marker.valence, marker.occurredAt)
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

    /** Applies a form change, unless a save runs, a restored save is still being checked, or an edit is still being read. */
    private fun edit(change: (Form) -> Form) = form.update {
        if (it.locked) it else change(it)
    }

    /** The form takes no change: a save runs or is being checked, or an edit is unread or deleted. */
    private val Form.locked: Boolean get() = settling || saving || deleted || (entryId != null && loaded == null)

    /** Moves the check-in to [at]; a new check-in then saves at that time instead of the clock's. */
    fun setOccurredAt(at: Instant) = edit { it.copy(occurredAt = at) }

    fun selectFace(face: Face) = edit { it.copy(face = face) }

    /** Selecting the current step again clears it, so energy stays optional. */
    fun selectEnergy(step: EnergyStep?) = edit { it.copy(energy = step) }

    /**
     * Toggle: flips on and off. Count: adds 1. Value: no-op (use [setTrackerValue]).
     */
    fun tapTracker(id: Long) {
        when (trackerKinds.value[id]) {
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
        if (entryId != null || savedState.contains(CHECKIN_SEEDED_WITH_KEY)) return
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
     * The people picker's choice (#199): exactly [ids] are "with". Someone already marked keeps their mode,
     * and all of them stay on the chips for this check-in even if unmarked later. The choice can come back
     * before a restored form is ready (its check-in still being read): this waits for that, and returns
     * once the form holds the choice.
     */
    suspend fun setPeople(ids: Collection<Long>) {
        form.first { !it.locked }
        edit { f -> f.copy(with = f.with.filterKeys { it in ids } + (ids - f.with.keys).associateWith { null }, picked = ids.toSet()) }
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
        if (queuedPhotos.isEmpty() || f.saving || f.saved || f.deleted || f.restoringPhotos || f.addingPhotos) return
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
        val f = form.value
        if (f.saving || f.saved || f.deleted || (entryId != null && f.loaded == null)) return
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
        val id = entryId
        if (id != null) {
            saveEdit(id, f, face)
            return
        }
        form.update { it.copy(saving = true, error = null) }
        val note = f.note.trim()
        // Kept until the form closes: if Android keeps the saved state meanwhile and the process
        // dies, the restored form can find what this save wrote (see settleInterruptedSave). Its time
        // is null while the chips follow the clock: the check-in is then saved at save time.
        val startedAt = clock.now()
        savedState[CHECKIN_SAVING_KEY] =
            SaveMarker(startedAt.toEpochMilliseconds(), note.hashCode(), face.valence, f.occurredAt?.toEpochMilliseconds()).encode()
        viewModelScope.launch {
            // Someone deleted or archived since they were marked (People opens above the check-in) has no
            // chip left to unmark: they're left out, or the contact row would break its foreign key. The
            // list is read now, not taken from the screen's state, which may be stale after a stop.
            val live = livePeopleIds(keepArchived = emptySet())
            val draft = CheckInDraft(
                mood = Mood(face.valence, f.energy?.energy),
                taps = f.taps.map { (id, v) -> TrackerTap(id, v) },
                with = f.with.filterKeys { id -> live?.contains(id) ?: true }.map { (id, mode) -> WithPerson(id, mode) },
                note = note,
                photos = f.photos,
                occurredAt = f.occurredAt,
            )
            val result = journal.saveCheckIn(draft)
            if (result !is DataResult.Success) savedState.remove<String>(CHECKIN_SAVING_KEY)
            // The moment is read after the save is confirmed; its read never blocks the close.
            val moment = (result as? DataResult.Success)?.let { moments.build(it.data, face, f.photos.firstOrNull(), f.occurredAt ?: startedAt) }
            form.update {
                when (result) {
                    is DataResult.Success -> it.copy(saving = false, saved = true, moment = moment)
                    else -> it.copy(saving = false, error = uiText(Res.string.message_could_not_save))
                }
            }
        }
    }

    /**
     * Rewrites the edited check-in from the form (#162): no save marker (repeating it writes the same
     * values) and no save moment. A face or energy step left as read keeps the stored value exactly.
     * People archived since are left out unless the check-in was already with them; deleted ones always.
     */
    private fun saveEdit(id: Long, f: Form, face: Face) {
        val loaded = f.loaded ?: return
        form.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val live = livePeopleIds(keepArchived = loaded.with.keys)
            val valence = loaded.mood?.valence?.takeIf { face == loaded.face } ?: face.valence
            val energy = if (f.energy == loaded.energy) loaded.mood?.energy else f.energy?.energy
            val draft = CheckInDraft(
                mood = Mood(valence, energy),
                taps = f.taps.map { (trackerId, v) -> TrackerTap(trackerId, v) },
                with = f.with.filterKeys { person -> live?.contains(person) ?: true }.map { (person, mode) -> WithPerson(person, mode) },
                note = f.note.trim(),
                photos = f.photos,
                occurredAt = f.occurredAt ?: loaded.occurredAt,
            )
            val result = journal.updateCheckIn(id, draft)
            form.update {
                if (result is DataResult.Success) {
                    it.copy(saving = false, saved = true)
                } else {
                    it.copy(saving = false, error = uiText(Res.string.message_could_not_save))
                }
            }
        }
    }

    /** Deletes the edited check-in (the screen asked first); the form then closes. */
    fun delete() {
        val id = entryId ?: return
        val f = form.value
        if (f.saving || f.saved || f.deleted || f.settling) return
        form.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = journal.delete(id)
            form.update {
                if (result is DataResult.Success) {
                    it.copy(saving = false, deleted = true)
                } else {
                    it.copy(saving = false, error = uiText(Res.string.message_could_not_delete))
                }
            }
        }
    }

    /**
     * The people who can be "with" right now (not deleted, and not archived unless in [keepArchived]);
     * null if the list can't be read (the save then decides).
     */
    private suspend fun livePeopleIds(keepArchived: Set<Long>): Set<Long>? = try {
        people.people().first().filter { !it.archived || it.id in keepArchived }.mapTo(HashSet()) { it.id }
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
