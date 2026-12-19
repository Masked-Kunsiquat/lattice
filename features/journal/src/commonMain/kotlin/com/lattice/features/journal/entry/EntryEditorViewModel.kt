package com.lattice.features.journal.entry

import com.lattice.core.data.mood.Face
import com.lattice.core.data.util.findCause
import com.lattice.core.ui.components.MomentUi
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import co.touchlab.kermit.Logger
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PersonRef
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.model.TrackerUse
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.photos.PHOTO_ADD_ERROR
import com.lattice.features.journal.photos.PHOTO_SAVING_ERROR
import com.lattice.features.journal.photos.STAGED_PHOTOS_KEY
import com.lattice.features.journal.photos.mergeRestored
import com.lattice.features.journal.photos.restoreStaged
import com.lattice.features.journal.photos.stagePhotos
import com.lattice.features.journal.photos.toSaved
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_could_not_add_person
import com.lattice.features.journal.resources.message_could_not_delete
import com.lattice.features.journal.resources.message_could_not_save
import com.lattice.features.journal.resources.message_handle_taken
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

data class EntryEditorUiState(
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val isNew: Boolean = true,
    /** A check-in keeps its mood (it can change but not be cleared) and shows taps and "with" read-only. */
    val isCheckIn: Boolean = false,
    val text: String = "",
    val mood: Mood? = null,
    val occurredAt: Instant = Instant.fromEpochMilliseconds(0),
    /** The clock's zone, for showing and editing [occurredAt]. */
    val zone: TimeZone = TimeZone.UTC,
    val trackers: List<TrackerUse> = emptyList(),
    val withPeople: List<PersonRef> = emptyList(),
    /** The draft's photos in order. */
    val photos: List<PhotoRef> = emptyList(),
    /** True while picked photos are being read and stored. */
    val addingPhotos: Boolean = false,
    /** True while photos staged before a recreation are being checked and put back. */
    val restoringPhotos: Boolean = false,
    val saving: Boolean = false,
    /** True once everything is done (saved, and any unknown-handle prompt answered). */
    val saved: Boolean = false,
    /** A new entry's save moment (#125), shown once [saved]; null for an edit or a restored save. */
    val moment: MomentUi? = null,
    /** True from restoring a save marker until its lookup succeeds: the form can't be edited meanwhile. */
    val settling: Boolean = false,
    /** The entry's id once it is saved (for a new entry, the id it was given). */
    val savedId: Long? = null,
    val deleted: Boolean = false,
    /** Lowercase handles in the saved text that match no person; the sheet asks about each. */
    val pendingNewPeople: Set<String> = emptySet(),
    /** Handles whose create is running; their rows are disabled and the sheet can't be dismissed. */
    val addingHandles: Set<String> = emptySet(),
    /** Per-handle create failures, shown on that handle's row. */
    val pendingErrors: Map<String, UiText> = emptyMap(),
    val error: UiText? = null,
    /** What was loaded, or last saved: [isDirty] compares against it. Null until loaded. */
    val baseline: EditorBaseline? = null,
) {
    /** A failed restore check can always be retried; otherwise the form needs something to save. */
    val canSave: Boolean
        get() = loaded && !saving && (
            settling || (!saved && !addingPhotos && !restoringPhotos && (text.isNotBlank() || mood != null || photos.isNotEmpty()))
        )

    /** Photos can be added or removed: the draft is complete and no save is running. */
    val photosEditable: Boolean
        get() = loaded && !notFound && !saving && !saved && !settling

    /** True when text, mood, time or photos differ from [baseline], or photos are still being added, so leaving would lose changes. */
    val isDirty: Boolean
        get() = baseline != null && (
            addingPhotos || text != baseline.text || mood != baseline.mood || occurredAt != baseline.occurredAt ||
                photos.map { it.fileName } != baseline.photos.map { it.fileName }
            )
}

/** The editable fields as last loaded or saved. */
data class EditorBaseline(val text: String, val mood: Mood?, val occurredAt: Instant, val photos: List<PhotoRef> = emptyList())

private val log = Logger.withTag("EntryEditor")

private val GENERIC_ADD_ERROR: UiText = uiText(Res.string.message_could_not_add_person)

class EntryEditorViewModel(
    private val journal: JournalRepository,
    private val people: PeopleRepository,
    private val clock: AppClock,
    private val photoStore: PhotoStore,
    private val savedState: SavedStateHandle,
    private val moments: SaveMoments,
) : ViewModel() {

    private val _state = MutableStateFlow(EntryEditorUiState())
    val state: StateFlow<EntryEditorUiState> = _state.asStateFlow()

    private var started = false
    private var entryId: Long? = null

    init {
        // Mirror the unsaved form into the saved state, so a background kill doesn't lose it. Nothing
        // is touched before the load, which reads it first.
        viewModelScope.launch {
            // Only the saved fields: photo, error and saving flags don't re-encode the draft.
            _state.filter { it.loaded }
                .map { s -> if (!s.saved && s.isDirty) EditorDraft.of(s.text, s.mood, s.occurredAt) else null }
                .distinctUntilChanged()
                .collect { draft ->
                    if (draft == null) {
                        savedState.remove<String>(EDITOR_DRAFT_KEY)
                        return@collect
                    }
                    val encoded = draft.encode()
                    // Over the cap the last draft that fit stays: a kill then loses only the newest text.
                    if (encoded.length <= DRAFT_TEXT_CAP) savedState[EDITOR_DRAFT_KEY] = encoded
                }
        }
    }

    /**
     * Opens a new entry (null) or an existing one. Only the first call counts, so recomposition is harmless.
     * A new entry starts from [startText] and [startFace] (the timeline composer's hand-off) unless a kept draft wins.
     */
    fun load(id: Long?, startText: String? = null, startFace: Face? = null) {
        if (started) return
        started = true
        entryId = id
        // A form kept from before a background kill: the owner was editing, so it wins.
        val draft = EditorDraft.decode(savedState[EDITOR_DRAFT_KEY])
        if (id == null) {
            val now = clock.now()
            _state.update {
                it.copy(
                    loaded = true,
                    isNew = true,
                    text = draft?.text ?: startText ?: it.text,
                    mood = if (draft != null) draft.mood else startFace?.let { f -> Mood(f.valence, null) } ?: it.mood,
                    occurredAt = draft?.occurredAt ?: now,
                    zone = clock.timeZone(),
                    baseline = EditorBaseline(it.text, it.mood, now),
                )
            }
            restoreStagedPhotos()
            // Picks held across a recreation can arrive before this; with no restore running they go in now.
            stageQueuedPhotos()
            settleInterruptedSave()
            return
        }
        // Saving an existing entry again only updates it: nothing to settle.
        savedState.remove<String>(EDITOR_SAVING_KEY)
        viewModelScope.launch {
            val item = journal.item(id).first()
            // Photos staged before a recreation win over the saved ones (they hold the user's unsaved changes).
            val staged = restoreStaged(
                savedState.get<List<String>>(STAGED_PHOTOS_KEY),
                photoStore,
                kept = item?.photos.orEmpty().mapTo(HashSet()) { it.fileName },
            )
            _state.update {
                if (item == null) {
                    it.copy(loaded = true, notFound = true, zone = clock.timeZone())
                } else {
                    it.copy(
                        loaded = true,
                        isNew = false,
                        isCheckIn = item.kind == EntryKind.CHECKIN,
                        text = draft?.text ?: item.text,
                        mood = if (draft != null) draft.mood else item.mood,
                        occurredAt = draft?.occurredAt ?: item.occurredAt,
                        zone = clock.timeZone(),
                        trackers = item.trackers,
                        withPeople = item.withPeople,
                        photos = staged ?: item.photos,
                        baseline = EditorBaseline(item.text, item.mood, item.occurredAt, item.photos),
                    )
                }
            }
            // Picks that came in while the entry was read go after its photos.
            stageQueuedPhotos()
        }
    }

    fun setText(text: String) = edit { it.copy(text = text) }

    fun setMood(mood: Mood) = edit { it.copy(mood = mood) }

    /** No-op for a check-in: it always has a mood. */
    fun clearMood() = edit { if (it.isCheckIn) it else it.copy(mood = null) }

    fun setOccurredAt(at: Instant) = edit { it.copy(occurredAt = at) }

    /** Applies a form change, unless a save runs or a restored save is still being checked. */
    private fun edit(change: (EntryEditorUiState) -> EntryEditorUiState) =
        _state.update { if (it.settling || it.saving) it else change(it) }

    private fun restoreStagedPhotos() {
        val saved = savedState.get<List<String>>(STAGED_PHOTOS_KEY) ?: return
        _state.update { it.copy(restoringPhotos = true) }
        viewModelScope.launch {
            try {
                val staged = restoreStaged(saved, photoStore) ?: return@launch
                _state.update { it.copy(photos = it.photos.mergeRestored(staged)) }
                savedState[STAGED_PHOTOS_KEY] = _state.value.photos.toSaved()
            } finally {
                _state.update { it.copy(restoringPhotos = false) }
            }
            stageQueuedPhotos()
        }
    }

    /** Picks waiting for the draft to be complete (loaded, restored) or for the batch before them. */
    private val queuedPhotos = mutableListOf<suspend () -> ByteArray>()

    /**
     * Stores each picked photo and appends it to the draft, in the order picked. Picks that arrive
     * before the draft is complete, or while a batch is stored, wait their turn. A refused or
     * unreadable one shows [PHOTO_ADD_ERROR]; the rest still go in. During a save none are added.
     */
    fun addPhotos(sources: List<suspend () -> ByteArray>) {
        if (sources.isEmpty()) return
        val s = _state.value
        if (s.saving || s.saved) {
            _state.update { it.copy(error = PHOTO_SAVING_ERROR) }
            return
        }
        queuedPhotos += sources
        stageQueuedPhotos()
    }

    private fun stageQueuedPhotos() {
        val s = _state.value
        if (queuedPhotos.isEmpty() || !s.photosEditable || s.restoringPhotos || s.addingPhotos) return
        val sources = queuedPhotos.toList()
        queuedPhotos.clear()
        _state.update { it.copy(addingPhotos = true, error = null) }
        viewModelScope.launch {
            val batch = try {
                stagePhotos(sources, photoStore)
            } catch (e: Throwable) {
                _state.update { it.copy(addingPhotos = false) }
                throw e
            }
            _state.update {
                it.copy(
                    photos = it.photos + batch.added,
                    addingPhotos = false,
                    error = if (batch.refused) PHOTO_ADD_ERROR else null,
                )
            }
            savedState[STAGED_PHOTOS_KEY] = _state.value.photos.toSaved()
            stageQueuedPhotos()
        }
    }

    /** Drops the photo from the draft only; a saved photo's file goes when the entry is saved. Ignored during a save. */
    fun removePhoto(fileName: String) {
        if (!_state.value.photosEditable) return
        _state.update { s -> s.copy(photos = s.photos.filterNot { it.fileName == fileName }) }
        savedState[STAGED_PHOTOS_KEY] = _state.value.photos.toSaved()
    }

    /** A restored marker whose lookup failed: Save looks again instead of saving. */
    private var unsettled: SaveMarker? = null

    /**
     * A new entry's editor restored with a save marker was saved, or was being saved, when Android
     * kept the state: if that entry is in the database, the save went through and the editor is
     * done (a second save would add a duplicate). The form is locked while this is checked; a
     * failed check keeps it locked and Save checks again.
     */
    private fun settleInterruptedSave() {
        // The marker alone identifies the save: the draft may be gone (cleared by the save) or older.
        val marker = SaveMarker.decode(savedState[EDITOR_SAVING_KEY])
        if (marker == null) {
            savedState.remove<String>(EDITOR_SAVING_KEY)
            return
        }
        lookUpSave(marker)
    }

    private fun lookUpSave(marker: SaveMarker) {
        unsettled = null
        _state.update { it.copy(saving = true, settling = true, error = null) }
        viewModelScope.launch {
            val found = journal.findSaved(marker.since, EntryKind.ENTRY, marker.textHash, marker.valence, marker.occurredAt)
            if (found !is DataResult.Success) {
                unsettled = marker
                _state.update { it.copy(saving = false, error = SETTLE_ERROR) }
                return@launch
            }
            val id = found.data
            if (id == null) {
                // The save never landed.
                savedState.remove<String>(EDITOR_SAVING_KEY)
                _state.update { it.copy(saving = false, settling = false) }
                return@launch
            }
            // The marker stays until the editor closes.
            entryId = id
            _state.update { s ->
                s.copy(saving = false, settling = false, saved = true, savedId = id, baseline = EditorBaseline(s.text, s.mood, s.occurredAt, s.photos))
            }
        }
    }

    fun save() {
        val s = _state.value
        if (!s.canSave) return
        if (s.settling) {
            unsettled?.let(::lookUpSave)
            return
        }
        _state.update { it.copy(saving = true, error = null) }
        val draft = EntryDraft(text = s.text.trim(), mood = s.mood, occurredAt = s.occurredAt, photos = s.photos)
        // Kept until the editor closes, through the new-people prompt and any later save of this
        // entry: if Android keeps the saved state meanwhile and the process dies, the restored draft
        // can find the entry (see settleInterruptedSave). A later save keeps the first start time,
        // since the entry was created then; a failed one puts the previous marker back.
        val previous: String? = savedState[EDITOR_SAVING_KEY]
        val startedMs = SaveMarker.decode(previous)?.startedMs ?: clock.now().toEpochMilliseconds()
        savedState[EDITOR_SAVING_KEY] =
            SaveMarker(startedMs, draft.text.hashCode(), draft.mood?.valence, draft.occurredAt.toEpochMilliseconds()).encode()
        viewModelScope.launch {
            val result = journal.saveEntry(entryId, draft)
            if (result !is DataResult.Success) {
                if (previous == null) savedState.remove<String>(EDITOR_SAVING_KEY) else savedState[EDITOR_SAVING_KEY] = previous
                _state.update { it.copy(saving = false, error = uiText(Res.string.message_could_not_save)) }
                return@launch
            }
            // From here on, saving again edits this entry rather than adding a second one.
            entryId = result.data
            // The entry is saved: a failure here only skips the new-people prompt.
            val unknown = try {
                journal.unknownHandles(draft.text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.e(e) { "unknown-handle lookup failed after save" }
                emptySet()
            }
            val savedAs = EditorBaseline(s.text, s.mood, s.occurredAt, s.photos)
            // Only a new entry is logging: an edit closes as before (#125). A later save keeps the first
            // moment; a restored save marker (previous != null) means this entry was saved before.
            val moment = s.moment ?: if (s.isNew && previous == null) {
                moments.build(result.data, s.mood?.let { Face.nearest(it.valence) }, s.photos.firstOrNull(), s.occurredAt)
            } else {
                null
            }
            _state.update {
                if (unknown.isEmpty()) it.copy(saving = false, saved = true, savedId = result.data, baseline = savedAs, moment = moment)
                else it.copy(saving = false, savedId = result.data, pendingNewPeople = unknown, pendingErrors = emptyMap(), baseline = savedAs, moment = moment)
            }
        }
    }

    /** Test seam: how a person is created (display name, handle). Defaults to the repository. */
    internal var createPerson: suspend (displayName: String, handle: String) -> DataResult<Long> =
        { name, handle -> people.create(name, handle) }

    /** Creates the person (which relinks earlier mentions). A failure stays on that handle's row. */
    fun addPerson(handle: String, displayName: String) {
        if (handle !in _state.value.pendingNewPeople) return
        // Claim the handle atomically so a double tap can't start a second create.
        val before = _state.getAndUpdate {
            if (handle in it.addingHandles) it
            else it.copy(addingHandles = it.addingHandles + handle, pendingErrors = it.pendingErrors - handle)
        }
        if (handle in before.addingHandles) return
        viewModelScope.launch {
            val failure: UiText? = try {
                when (val r = createPerson(displayName, handle)) {
                    is DataResult.Success -> null
                    is DataResult.Error -> describe(r.throwable)
                    DataResult.Loading -> GENERIC_ADD_ERROR
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                GENERIC_ADD_ERROR
            } finally {
                // Every path leaves the handle no longer in flight, so the sheet can always be dismissed.
                _state.update { it.copy(addingHandles = it.addingHandles - handle) }
            }
            if (failure == null) resolve(handle)
            else _state.update { it.copy(pendingErrors = it.pendingErrors + (handle to failure)) }
        }
    }

    /** "Not now": leaves the handle as plain text. Ignored while that handle is being added. */
    fun skipPerson(handle: String) {
        if (handle in _state.value.addingHandles) return
        resolve(handle)
    }

    /** The sheet was dismissed: "Not now" for every remaining handle, unless an add is running. */
    fun dismissPending() {
        if (_state.value.addingHandles.isNotEmpty()) return
        _state.update { it.copy(pendingNewPeople = emptySet(), pendingErrors = emptyMap(), saved = true) }
    }

    private fun resolve(handle: String) = _state.update {
        val left = it.pendingNewPeople - handle
        it.copy(
            pendingNewPeople = left,
            addingHandles = it.addingHandles - handle,
            pendingErrors = it.pendingErrors - handle,
            saved = left.isEmpty(),
        )
    }

    fun delete() {
        val id = entryId ?: return
        viewModelScope.launch {
            when (journal.delete(id)) {
                is DataResult.Success -> _state.update { it.copy(deleted = true) }
                else -> _state.update { it.copy(error = uiText(Res.string.message_could_not_delete)) }
            }
        }
    }

    private fun describe(e: Throwable): UiText {
        e.findCause<AppError.ValidationError.Refused>()?.let { return it.problem.text() }
        return e.findCause<AppError.ValidationError.HandleTaken>()?.let { uiText(Res.string.message_handle_taken, it.handle) }
            ?: GENERIC_ADD_ERROR
    }

    /** The day the save moment names its entry against. */
    fun today(): LocalDate = moments.today()

    /** The moment's "Remind me"; it finishes even as the editor closes. */
    fun remindMe() {
        val moment = _state.value.moment ?: return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { moments.remindMe(moment) }
    }

    /** The moment's "Not now" (or Back while it asks). */
    fun notNow() {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { moments.notNow() }
    }
}
