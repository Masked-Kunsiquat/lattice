package com.lattice.features.journal.form

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.TrackerDay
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
import com.lattice.features.journal.entry.PeoplePrompt
import com.lattice.features.journal.entry.PeoplePromptActions
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.photos.DraftPhotos
import com.lattice.features.journal.photos.PhotoForm
import com.lattice.features.journal.photos.PhotoStaging
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_could_not_delete
import com.lattice.features.journal.resources.message_could_not_save
import com.lattice.features.journal.resources.message_nothing_left
import com.lattice.features.journal.saving.DRAFT_TEXT_CAP
import com.lattice.features.journal.saving.SETTLE_ERROR
import com.lattice.features.journal.saving.SaveSettler
import com.lattice.features.journal.saving.Settling
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime

private const val RECENT_PEOPLE = 3

/** Set when "Write instead" was tapped, so a restored form keeps its text first. */
private const val FORM_WRITING_KEY = "form_writing"

private val log = Logger.withTag("EntryForm")

/** What the user has entered so far; the screen state is this joined with the board and people. */
private data class Form(
    val writing: Boolean = false,
    val face: Face? = null,
    val energy: EnergyStep? = null,
    /** trackerId to tap value (toggle: null, count: the count, value: the number). Insertion-ordered. */
    val taps: Map<Long, Double?> = emptyMap(),
    /** personId to contact mode, insertion-ordered. */
    val with: Map<Long, ContactMode?> = emptyMap(),
    /** People picked in the people picker or seeded, kept on the chips when unmarked; not content. */
    val picked: Set<Long> = emptySet(),
    val text: String = "",
    val textGeneration: Int = 0,
    /** The chosen time; null until the chips are moved (an edit gets it from its read). */
    val occurredAt: Instant? = null,
    val photos: DraftPhotos = DraftPhotos(),
    val saving: Boolean = false,
    /** True from restoring a save marker until its lookup succeeds: the form can't be edited meanwhile. */
    val settling: Boolean = false,
    val savedId: Long? = null,
    val peoplePrompt: PeoplePrompt = PeoplePrompt(),
    val saved: Boolean = false,
    val moment: MomentUi? = null,
    /** An edit's entry as it was read; null for a new one. */
    val loaded: Loaded? = null,
    /** An edit whose entry is still being read, or is gone. */
    val unread: Boolean = false,
    val deleted: Boolean = false,
    val notFound: Boolean = false,
    val error: UiText? = null,
) {
    /** The form takes no change: it is unread, a save runs or is being checked, or there is nothing left to do but close. */
    val locked: Boolean get() = unread || saving || settling || saved || deleted || peoplePrompt.pending.isNotEmpty()

    val hasContent: Boolean
        get() = face != null || text.isNotBlank() || taps.isNotEmpty() || with.isNotEmpty() || photos.refs.isNotEmpty()

    /** A failed restore check can always be retried; otherwise there must be something to save. */
    val canSave: Boolean get() = !saving && (settling || (!locked && hasContent && !photos.adding && !photos.restoring))

    /** An edit's face or energy left as read keeps the stored value exactly (it may lie between two faces). */
    fun mood(): Mood? {
        val stored = loaded?.mood
        val valence = (if (stored != null && face == loaded.face) stored.valence else face?.valence) ?: return null
        val sameEnergy = stored != null && energy == loaded.energy
        return Mood(valence, if (sameEnergy) stored.energy else energy?.energy)
    }

    fun toDraft() = FormDraft(
        face = face?.name,
        energy = energy?.name,
        taps = taps.map { (id, v) -> DraftTap(id, v) },
        with = with.map { (id, mode) -> DraftPerson(id, mode?.name) },
        picked = picked.toList(),
        text = text,
        occurredAtMs = occurredAt?.toEpochMilliseconds(),
    )

    /** With what [draft] kept; an unknown enum name restores as null (or drops its person's mode). */
    fun restored(draft: FormDraft) = copy(
        face = Face.entries.firstOrNull { it.name == draft.face },
        energy = EnergyStep.entries.firstOrNull { it.name == draft.energy },
        taps = draft.taps.associate { it.trackerId to it.value },
        with = draft.with.associate { w -> w.personId to ContactMode.entries.firstOrNull { it.name == w.mode } },
        picked = draft.picked.toSet(),
        text = draft.text,
        occurredAt = draft.occurredAtMs?.let(Instant::fromEpochMilliseconds),
    )
}

/**
 * An edited entry as read from the database, in the form's terms: what an edit's changes are compared
 * against, and what the form must not lose ([mood] exactly as stored, the off-board trackers it tapped,
 * the archived people it was with).
 */
private data class Loaded(
    val mood: Mood?,
    val taps: Map<Long, Double?>,
    val with: Map<Long, ContactMode?>,
    val text: String,
    val photos: List<PhotoRef>,
    val occurredAt: Instant,
) {
    val face: Face? = mood?.let { Face.nearest(it.valence) }
    val energy: EnergyStep? = mood?.energy?.let { EnergyStep.nearest(it) }
}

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

private fun EntryDraft.isEmpty(): Boolean =
    mood == null && text.isEmpty() && photos.isNullOrEmpty() && taps.isNullOrEmpty() && with.isNullOrEmpty()

/** What the screen joins the form with. */
private class Around(
    val board: List<TrackerEntity> = emptyList(),
    val trackers: List<TrackerEntity> = emptyList(),
    val everyone: List<PersonSummary> = emptyList(),
    val names: Map<String, String> = emptyMap(),
)

/**
 * The one form for an entry (#180): any of a mood, trackers, "with" people, text and photos, new or saved
 * before. Its unsaved content is mirrored into the saved state ([FormDraft]), and a new entry's save is
 * never repeated after a background kill ([SaveSettler]).
 */
class EntryFormViewModel(
    private val start: FormStart,
    private val journal: JournalRepository,
    private val trackers: TrackerRepository,
    private val people: PeopleRepository,
    photoStore: PhotoStore,
    private val savedState: SavedStateHandle,
    private val clock: AppClock,
    private val moments: SaveMoments,
) : ViewModel(),
    EntryFormActions {

    private val entryId: Long? = start.entryId

    private val form = MutableStateFlow(Form())

    /** A new entry's form restored in the middle of a save closes as saved if that save landed; it is locked while this is checked. */
    private val settler = SaveSettler(journal, savedState, clock, FORM_SAVING_KEY, viewModelScope, ::onSettling)

    private val photos = PhotoStaging(
        photoStore,
        savedState,
        viewModelScope,
        object : PhotoForm {
            override val draftPhotos get() = form.value.photos
            override val photosEditable get() = !form.value.locked
            override val photosRefused get() = form.value.run { saving || saved }
            override fun changePhotos(change: (DraftPhotos) -> DraftPhotos) = form.update { it.copy(photos = change(it.photos)) }
            override fun showPhotoError(error: UiText?) = form.update { it.copy(error = error) }
        },
    )

    /**
     * When a new entry's form was opened for writing: its time until it is moved, so something begun before
     * midnight stays on that day. A form opened from a face follows the clock instead.
     */
    private val openedAt: Instant?

    init {
        // A form kept from before a background kill comes back first, then is mirrored on every change.
        val kept = FormDraft.read(savedState)
        val seeded = savedState.contains(FORM_SEEDED_KEY)
        savedState[FORM_SEEDED_KEY] = true
        openedAt = if (start.writing && entryId == null) keptOpening() else null
        val blank = Form(writing = start.writing || savedState.contains(FORM_WRITING_KEY), unread = entryId != null)
        form.value = when {
            kept != null -> blank.restored(kept)

            seeded || entryId != null -> blank

            else -> blank.copy(
                face = start.face,
                text = start.text.orEmpty(),
                with = listOfNotNull(start.withPerson).associateWith { null },
                picked = setOfNotNull(start.withPerson),
            )
        }
        if (entryId == null) {
            settler.restore()
            photos.restore()
        } else {
            // Repeating an update writes the same values: a restored edit needs no lookup and just unlocks.
            settler.forget()
            load(entryId, restoredDraft = kept != null)
        }
        viewModelScope.launch {
            // Only the kept fields: photo, error and saving flags don't re-encode the draft. An edit touches none before its read.
            form.map { f -> if (f.unread) null else Mirror(f.toDraft().takeIf { f.worthKeeping() }) }
                .distinctUntilChanged()
                .collect { mirror ->
                    if (mirror == null) return@collect
                    val encoded = mirror.draft?.encode()
                    if (encoded == null) {
                        savedState.remove<String>(FORM_DRAFT_KEY)
                    } else if (encoded.length <= DRAFT_TEXT_CAP) {
                        // Over the cap the last form that fit stays: a kill then loses only the newest text.
                        savedState[FORM_DRAFT_KEY] = encoded
                    }
                }
        }
    }

    /** The draft to keep in the saved state; none once the form is clean, saved or deleted. */
    private data class Mirror(val draft: FormDraft?)

    private fun Form.worthKeeping(): Boolean = !saved && !deleted && (if (entryId != null) differsFromLoaded() else toDraft() != FormDraft())

    private fun keptOpening(): Instant {
        savedState.get<Long>(FORM_OPENED_KEY)?.let { return Instant.fromEpochMilliseconds(it) }
        return clock.now().also { savedState[FORM_OPENED_KEY] = it.toEpochMilliseconds() }
    }

    /**
     * Reads the edited entry once into the form (a restored draft wins) with its own photos, or the ones
     * staged before a recreation. The form is locked until then; picked photos wait. With text and neither
     * trackers nor people, it opens with the text first.
     */
    private fun load(id: Long, restoredDraft: Boolean) {
        viewModelScope.launch {
            val item = journal.item(id).first()
            if (item == null) {
                form.update { it.copy(notFound = true) }
                return@launch
            }
            val kinds = trackers.all().first().associate { it.id to it.kind }
            val loaded = Loaded(
                mood = item.mood,
                taps = formTaps(item.trackers, kinds),
                with = journal.contactModes(id).first(),
                text = item.text,
                photos = item.photos,
                occurredAt = item.occurredAt,
            )
            val staged = photos.restoredOr(item.photos)
            form.update { f ->
                val base = if (restoredDraft) {
                    f
                } else {
                    f.copy(
                        face = loaded.face,
                        energy = loaded.energy,
                        taps = loaded.taps,
                        with = loaded.with,
                        text = loaded.text,
                        occurredAt = loaded.occurredAt,
                    )
                }
                base.copy(
                    loaded = loaded,
                    unread = false,
                    writing = loaded.text.isNotBlank() && loaded.taps.isEmpty() && loaded.with.isEmpty(),
                    textGeneration = f.textGeneration + 1,
                    photos = f.photos.copy(refs = staged),
                )
            }
            photos.stageQueued()
        }
    }

    private fun Form.differsFromLoaded(): Boolean = loaded != null && (
        photos.adding || face != loaded.face || energy != loaded.energy || taps != loaded.taps || with != loaded.with ||
            text != loaded.text || occurredAt != loaded.occurredAt || photos.refs.map { it.fileName } != loaded.photos.map { it.fileName }
        )

    /** Anything beyond what a new form was opened with. A face alone is one tap, so it is never asked about; nor is the person Today marked. */
    private fun Form.hasExtras(): Boolean = occurredAt != null || energy != null || taps.isNotEmpty() || text.isNotBlank() ||
        photos.adding || photos.refs.isNotEmpty() || with.any { (id, mode) -> id != start.withPerson || mode != null }

    /** Every tracker's kind (off-board and archived too: an edit shows the trackers it tapped). */
    private var trackerKinds: Map<Long, TrackerKind> = emptyMap()

    /** Bumped when the screen resumes, so the day is read again (and the midnight wait restarts). */
    private val dayCheck = MutableStateFlow(0)

    /**
     * Today's date: read again on resume ([refreshDay]) and, while the state is collected (the
     * screen is open), at each midnight and at least every minute, so the line follows the day an
     * entry would be saved on.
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
    private val today: Flow<Pair<LocalDate, Map<Long, TrackerDay>>> = combine(form, days) { _, _ -> clock.today() }
        .distinctUntilChanged()
        .flatMapLatest { day -> journal.trackerDay(day).map { day to it } }

    /** The form can do without the people list and the names: one that can't be read only leaves them empty. */
    private fun <T> Flow<T>.orEmpty(what: String, empty: T): Flow<T> = catch { e ->
        if (e is CancellationException) throw e
        log.w { "$what unreadable: ${e::class.simpleName}" }
        emit(empty)
    }

    private val around = combine(
        trackers.board(),
        trackers.all(),
        people.people().orEmpty("people list", emptyList()),
        journal.handleNames().orEmpty("handle names", emptyMap()),
    ) { board, all, everyone, names ->
        trackerKinds = all.associate { it.id to it.kind }
        Around(board, all, everyone, names)
    }

    // The first value holds the form itself, so a field starts from its text and the header's chips from the device's zone.
    val state: StateFlow<EntryFormUiState> = combine(form, around, today) { f, around, (day, soFar) -> uiState(f, around, day, soFar) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), uiState(form.value, Around(), clock.today(), emptyMap()))

    private fun uiState(f: Form, around: Around, day: LocalDate, soFar: Map<Long, TrackerDay>): EntryFormUiState {
        val zone = clock.timeZone()
        val at = f.occurredAt ?: openedAt
        val isToday = at == null || at.toLocalDateTime(zone).date == day
        return EntryFormUiState(
            loading = f.unread,
            writing = f.writing,
            face = f.face,
            energy = f.energy,
            board = tiles(f, around),
            earlierToday = if (entryId == null && isToday) earlierToday(f, around.board, soFar) else emptyList(),
            people = chips(f, around.everyone),
            text = f.text,
            textGeneration = f.textGeneration,
            textBudget = f.toDraft().textBudget(DRAFT_TEXT_CAP),
            photos = f.photos.refs,
            addingPhotos = f.photos.adding || f.photos.restoring,
            editable = !f.locked,
            canSave = f.canSave,
            saved = f.saved,
            savedId = f.savedId,
            moment = f.moment.takeIf { f.saved },
            peoplePrompt = f.peoplePrompt,
            error = f.error,
            editing = entryId != null,
            hasContent = f.hasContent,
            changed = if (entryId != null) f.differsFromLoaded() else f.hasExtras(),
            occurredAt = at,
            isToday = isToday,
            zone = zone,
            everyone = around.everyone,
            names = around.names,
            deleted = f.deleted,
            notFound = f.notFound,
        )
    }

    /** The board's trackers, then the ones the form holds a tap on (or an edit's entry did) that aren't on it, archived included. */
    private fun tiles(f: Form, around: Around): List<BoardTracker> {
        val boardIds = around.board.mapTo(HashSet()) { it.id }
        val tapped = f.loaded?.taps?.keys.orEmpty() + f.taps.keys
        return (around.board + around.trackers.filter { it.id in tapped && it.id !in boardIds }).map { t ->
            val v = f.taps[t.id]
            BoardTracker(
                id = t.id,
                emoji = t.emoji,
                label = t.label,
                kind = t.kind,
                unit = t.unit,
                active = t.id in f.taps,
                count = if (t.kind == TrackerKind.COUNT && v != null) v.toInt() else 0,
                value = if (t.kind == TrackerKind.VALUE) v else null,
            )
        }
    }

    /** The day so far: earlier entries' events, a count adding this form's taps (which are saved on their own). */
    private fun earlierToday(f: Form, board: List<TrackerEntity>, soFar: Map<Long, TrackerDay>): List<EarlierTracker> =
        board.mapNotNull { t ->
            val day = soFar[t.id] ?: return@mapNotNull null
            val amount = when (t.kind) {
                TrackerKind.COUNT -> day.total + (f.taps[t.id] ?: 0.0)
                TrackerKind.VALUE -> day.last
                TrackerKind.TOGGLE -> null
            }
            EarlierTracker(t.id, t.emoji, t.label, t.kind, t.unit, amount)
        }

    private fun chips(f: Form, everyone: List<PersonSummary>): List<PersonChip> {
        fun chip(p: PersonSummary) = PersonChip(p.id, p.displayName, p.id in f.with, f.with[p.id])
        val all = everyone.filter { !it.archived }.map(::chip)
        // An edit shows the archived people it was with (marked or not), so none is lost unseen.
        val archivedWith = everyone.filter { it.archived && f.loaded?.with?.containsKey(it.id) == true }.map(::chip)
        return all.take(RECENT_PEOPLE) + all.drop(RECENT_PEOPLE).filter { it.selected || it.id in f.picked } + archivedWith
    }

    /** Reads today's date again (the screen calls it on resume): the day may have changed. */
    fun refreshDay() = dayCheck.update { it + 1 }

    /** The time a new entry's chips show while it follows the clock, in the app's current time zone. */
    fun localNow(): LocalDateTime = clock.now().toLocalDateTime(clock.timeZone())

    private fun onSettling(step: Settling) {
        form.update {
            when (step) {
                Settling.Checking -> it.copy(saving = true, settling = true, error = null)
                Settling.Failed -> it.copy(saving = false, error = SETTLE_ERROR)
                Settling.NotSaved -> it.copy(saving = false, settling = false)
                is Settling.Saved -> it.copy(saving = false, settling = false, savedId = step.id, saved = true)
            }
        }
        if (step == Settling.NotSaved) photos.stageQueued()
    }

    private fun edit(change: (Form) -> Form) = form.update { if (it.locked) it else change(it) }

    override fun setText(text: String) = edit { it.copy(text = text) }

    override fun selectFace(face: Face) = edit { if (it.face == face) it.copy(face = null, energy = null) else it.copy(face = face) }

    /** Energy belongs to a mood: without a face there is none to set. */
    override fun selectEnergy(step: EnergyStep?) = edit { if (it.face == null) it else it.copy(energy = step) }

    override fun setOccurredAt(at: Instant) = edit { it.copy(occurredAt = at) }

    override fun writeInstead() {
        savedState[FORM_WRITING_KEY] = true
        edit { it.copy(writing = true) }
    }

    override fun tapTracker(id: Long) {
        when (trackerKinds[id]) {
            TrackerKind.TOGGLE -> edit { f -> f.copy(taps = if (id in f.taps) f.taps - id else f.taps + (id to null)) }
            TrackerKind.COUNT -> edit { f -> f.copy(taps = f.taps + (id to ((f.taps[id] ?: 0.0) + 1.0))) }
            TrackerKind.VALUE, null -> Unit
        }
    }

    override fun resetTracker(id: Long) = edit { it.copy(taps = it.taps - id) }

    /** A value that isn't finite ("1e309" parses as infinity) counts as no value: JSON and the backup can't hold it. */
    override fun setTrackerValue(id: Long, value: Double?) = edit { f ->
        val kept = value?.takeIf { it.isFinite() }
        f.copy(taps = if (kept == null) f.taps - id else f.taps + (id to kept))
    }

    override fun toggleWith(personId: Long) = edit { f ->
        f.copy(with = if (personId in f.with) f.with - personId else f.with + (personId to null))
    }

    /**
     * The people picker's choice (#199): exactly [ids] are "with". Someone already marked keeps their mode,
     * and all of them stay on the chips for this entry even if unmarked later. The choice can come back
     * before a restored form is ready (its entry still being read): this waits for that, and returns
     * once the form holds the choice.
     */
    suspend fun setPeople(ids: Collection<Long>) {
        val _ = form.first { !it.locked }
        edit { f -> f.copy(with = f.with.filterKeys { it in ids } + (ids - f.with.keys).associateWith { null }, picked = ids.toSet()) }
    }

    override fun setMode(personId: Long, mode: ContactMode?) = edit { f ->
        if (personId in f.with) f.copy(with = f.with + (personId to mode)) else f
    }

    fun addPhotos(sources: List<suspend () -> ByteArray>) = photos.add(sources)

    override fun removePhoto(fileName: String) = photos.remove(fileName)

    override fun save() {
        val f = form.value
        if (!f.canSave) return
        if (f.settling) {
            settler.checkAgain()
            return
        }
        form.update { it.copy(saving = true, error = null) }
        val text = f.text.trim()
        val mood = f.mood()
        // Null while a new entry follows the clock: it is then saved at save time.
        val at = f.occurredAt ?: openedAt
        val startedAt = clock.now()
        viewModelScope.launch {
            val live = livePeopleIds(keepArchived = f.loaded?.with?.keys.orEmpty())
            val draft = EntryDraft(
                text = text,
                mood = mood,
                occurredAt = at,
                photos = f.photos.refs,
                taps = f.taps.map { (id, v) -> TrackerTap(id, v) },
                with = f.with.filterKeys { live?.contains(it) ?: true }.map { (id, mode) -> WithPerson(id, mode) },
            )
            if (draft.isEmpty()) {
                // Its only content was someone deleted or archived since: they have no chip to show it any more.
                form.update { it.copy(saving = false, with = emptyMap(), error = uiText(Res.string.message_nothing_left)) }
                return@launch
            }
            // Kept until the form closes, through the new-people prompt: if Android keeps the saved state meanwhile and
            // the process dies, the restored form can find what this save wrote. An edit needs none.
            if (entryId == null) settler.started(text, mood?.valence, at)
            val result = journal.saveEntry(entryId, draft)
            if (result !is DataResult.Success) {
                if (entryId == null) settler.failed()
                form.update { it.copy(saving = false, error = uiText(Res.string.message_could_not_save)) }
                return@launch
            }
            // Read after the save is confirmed; neither the moment nor the lookup can undo it. Only a new entry is logging (#125).
            val moment = if (entryId == null) moments.build(result.data, f.face, f.photos.refs.firstOrNull(), at ?: startedAt) else null
            val unknown = unknownHandles(text)
            form.update {
                it.copy(saving = false, savedId = result.data, moment = moment, saved = unknown.isEmpty(), peoplePrompt = PeoplePrompt(pending = unknown))
            }
        }
    }

    /** The handles in the saved text that belong to no one; a failed lookup only skips the new-people prompt. */
    private suspend fun unknownHandles(text: String): Set<String> = when (val found = journal.unknownHandles(text)) {
        is DataResult.Success -> found.data

        is DataResult.Error -> {
            log.e { "unknown-handle lookup failed after save: ${found.throwable::class.simpleName}" }
            emptySet()
        }

        DataResult.Loading -> emptySet()
    }

    /** Test seam: how a person is created (display name, handle). Defaults to the repository. */
    internal var createPerson: suspend (displayName: String, handle: String) -> DataResult<Long> =
        { name, handle -> people.create(name, handle) }

    private val peoplePromptActions = PeoplePromptActions(
        scope = viewModelScope,
        change = { change -> form.getAndUpdate { it.copy(peoplePrompt = change(it.peoplePrompt)) }.peoplePrompt },
        onFinished = { form.update { it.copy(saved = true) } },
    )

    override fun addPerson(handle: String, displayName: String) = peoplePromptActions.add(handle, displayName, createPerson)

    override fun skipPerson(handle: String) = peoplePromptActions.skip(handle)

    override fun dismissPending() = peoplePromptActions.dismiss()

    override fun delete() {
        val id = entryId ?: return
        if (form.value.locked) return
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
     * The people who can be "with" right now: not deleted, and not archived unless in [keepArchived]. Someone
     * deleted or archived since they were marked has no chip left to unmark, and a deleted one would break the
     * contact row's foreign key. Read now, not taken from the screen's state, which may be stale after a stop.
     * Null if the list can't be read (the save then decides).
     */
    private suspend fun livePeopleIds(keepArchived: Set<Long>): Set<Long>? = try {
        people.people().first().filter { !it.archived || it.id in keepArchived }.mapTo(HashSet()) { it.id }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The day the header's date and the save moment name the entry against. */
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
