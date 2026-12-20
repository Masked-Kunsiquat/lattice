package com.lattice.features.journal.timeline.composer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.components.MomentUi
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.entry.DRAFT_TEXT_CAP
import com.lattice.features.journal.entry.GENERIC_ADD_ERROR
import com.lattice.features.journal.entry.SETTLE_ERROR
import com.lattice.features.journal.entry.SaveMarker
import com.lattice.features.journal.entry.personAddError
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_could_not_save
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the composer shows. [generation] goes up whenever the view model replaces the text (a clear after
 * a save, a hand-off, a restore), so the screen resets its text field to [text] then.
 */
data class ComposerUiState(
    val text: String = "",
    val face: Face? = null,
    val saving: Boolean = false,
    /** True from restoring a save marker until its lookup succeeds: the box can't be edited meanwhile. */
    val settling: Boolean = false,
    /** Lowercase handles in the saved text that match no person; the sheet asks about each. */
    val pendingNewPeople: Set<String> = emptySet(),
    /** Handles whose create is running; their rows are disabled and the sheet can't be dismissed. */
    val addingHandles: Set<String> = emptySet(),
    /** Per-handle create failures, shown on that handle's row. */
    val pendingErrors: Map<String, UiText> = emptyMap(),
    val error: UiText? = null,
    /** The save moment of the entry just saved, until the screen has shown it. */
    val moment: MomentUi? = null,
    /** The entry the last send created, from the moment it is saved until its row has made its entrance. */
    val newestSaved: Long? = null,
    val generation: Int = 0,
    val people: List<PersonSummary> = emptyList(),
) {
    /** Saving, checking a restored save, or asking about new people: the box, faces and buttons are off. */
    val locked: Boolean get() = saving || settling || pendingNewPeople.isNotEmpty()

    /** A failed restore check can always be retried (the button checks again); otherwise there must be text to send. */
    val canSend: Boolean get() = !saving && (settling || (text.isNotBlank() && pendingNewPeople.isEmpty()))
}

private val log = Logger.withTag("Composer")

/**
 * The timeline composer's state (#129): a new ENTRY saved in place, never a check-in (so no "with" people
 * and no trackers). Its unsent box is mirrored into the [SavedStateHandle] (`composer_draft`) and each
 * send keeps a [SaveMarker] (`composer_saving`) until the box clears, so a kill never leads to a second
 * entry (the same rules as the entry editor's).
 */
class ComposerViewModel(
    private val journal: JournalRepository,
    private val people: PeopleRepository,
    private val clock: AppClock,
    private val savedState: SavedStateHandle,
    private val moments: SaveMoments,
) : ViewModel() {

    private val _state: MutableStateFlow<ComposerUiState>
    val state: StateFlow<ComposerUiState>

    /** The entry a send created (or a restored send found), until the box clears. */
    private var savedId: Long? = null

    /** True when this run made the entry, so its save moment plays; a restored save has none. */
    private var logged = false

    /**
     * The moment of this run's send, built right after the save: its save time (which the reminder offer schedules
     * from) must not move to when the prompts are answered. Shown when [finish] clears the box.
     */
    private var builtMoment: MomentUi? = null

    /** A restored marker whose lookup failed: Send looks again instead of saving. */
    private var unsettled: SaveMarker? = null

    init {
        // A box kept from before a background kill: the owner was typing, so it comes back.
        val draft = ComposerDraft.decode(savedState[COMPOSER_DRAFT_KEY])
        _state = MutableStateFlow(ComposerUiState(text = draft?.text.orEmpty(), face = draft?.faceOrNull))
        state = _state.asStateFlow()
        viewModelScope.launch {
            _state.map { s -> if (s.text.isEmpty() && s.face == null) null else ComposerDraft.of(s.text, s.face) }
                .distinctUntilChanged()
                .collect { d ->
                    if (d == null) {
                        savedState.remove<String>(COMPOSER_DRAFT_KEY)
                        return@collect
                    }
                    val encoded = d.encode()
                    // Over the cap the last draft that fit stays: a kill then loses only the newest text.
                    if (encoded.length <= DRAFT_TEXT_CAP) savedState[COMPOSER_DRAFT_KEY] = encoded
                }
        }
        viewModelScope.launch {
            people.people()
                .catch { e -> if (e is CancellationException) throw e else log.e(e) { "people list unreadable: no suggestions" } }
                .collect { list -> _state.update { it.copy(people = list) } }
        }
        settleInterruptedSave()
    }

    fun setText(text: String) {
        _state.update { s ->
            if (s.locked) s else s.copy(text = text, face = if (text.isBlank()) null else s.face)
        }
    }

    /**
     * Picks or unpicks [face]. False when the box is blank: the screen opens the check-in instead, as the
     * old face bar did. While locked the tap is swallowed (true).
     */
    fun tapFace(face: Face): Boolean {
        val s = _state.value
        if (s.locked) return true
        if (s.text.isBlank()) return false
        _state.update { it.copy(face = if (it.face == face) null else face) }
        return true
    }

    /** The box for the full editor (the ↗ button): its text and face, and the box clears. Null (and nothing cleared) while locked. [text] is the field's text now, so a keystroke from the last frame is never lost. */
    fun handOff(text: String): Pair<String, Face?>? {
        if (_state.value.locked) return null
        setText(text)
        val s = _state.value
        _state.update { it.copy(text = "", face = null, error = null, generation = it.generation + 1) }
        return s.text to s.face
    }

    /** Saves the box. [text] is the field's text now, so a keystroke from the last frame is never lost. */
    fun send(text: String) {
        setText(text)
        val s = _state.value
        if (!s.canSend) return
        if (s.settling) {
            unsettled?.let(::lookUpSave)
            return
        }
        // Claim the send atomically so a double tap can't start a second save.
        val claimed = _state.getAndUpdate { if (it.canSend && !it.settling) it.copy(saving = true, error = null) else it }
        if (!claimed.canSend || claimed.settling) return
        val at = clock.now()
        val draft = EntryDraft(text = claimed.text.trim(), mood = claimed.face?.let { Mood(it.valence, null) }, occurredAt = at)
        // Kept until the box clears, through the new-people prompt: if Android keeps the saved state and the
        // process dies, the restored composer can find the entry (see settleInterruptedSave).
        val previous: String? = savedState[COMPOSER_SAVING_KEY]
        savedState[COMPOSER_SAVING_KEY] =
            SaveMarker(at.toEpochMilliseconds(), draft.text.hashCode(), draft.mood?.valence, at.toEpochMilliseconds()).encode()
        viewModelScope.launch {
            val result = journal.saveEntry(null, draft)
            if (result !is DataResult.Success) {
                if (previous == null) savedState.remove<String>(COMPOSER_SAVING_KEY) else savedState[COMPOSER_SAVING_KEY] = previous
                _state.update { it.copy(saving = false, error = uiText(Res.string.message_could_not_save)) }
                return@launch
            }
            savedId = result.data
            logged = true
            // Named at once, before any prompt or the moment: the timeline brings the new row in now.
            _state.update { it.copy(newestSaved = result.data) }
            builtMoment = moments.build(result.data, claimed.face, null, at)
            askAboutNewPeopleOrFinish(draft.text)
        }
    }

    /** The entry is saved: a failed lookup only skips the new-people prompt. */
    private suspend fun askAboutNewPeopleOrFinish(text: String) {
        val unknown = try {
            journal.unknownHandles(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.e(e) { "unknown-handle lookup failed after save" }
            emptySet()
        }
        if (unknown.isEmpty()) {
            finish()
        } else {
            _state.update { it.copy(saving = false, settling = false, pendingNewPeople = unknown, pendingErrors = emptyMap()) }
        }
    }

    /** Everything is done: shows the moment (for a send of this run), clears the box and the saved state. */
    private suspend fun finish() {
        _state.updateAndGetBefore { it.copy(saving = true, settling = false, pendingNewPeople = emptySet(), pendingErrors = emptyMap()) }
        val id = savedId
        val moment = if (logged && id != null) builtMoment else null
        builtMoment = null
        savedState.remove<String>(COMPOSER_SAVING_KEY)
        savedId = null
        logged = false
        unsettled = null
        _state.update {
            it.copy(
                text = "", face = null, saving = false, settling = false, error = null,
                moment = moment, generation = it.generation + 1,
            )
        }
    }

    /** The state as it was before [change], which is applied. */
    private inline fun MutableStateFlow<ComposerUiState>.updateAndGetBefore(change: (ComposerUiState) -> ComposerUiState): ComposerUiState {
        while (true) {
            val before = value
            if (compareAndSet(before, change(before))) return before
        }
    }

    /**
     * A composer restored with a save marker sent, or was sending, when Android kept the state: if that
     * entry is in the database the send went through (a second would add a duplicate). The box is locked
     * while this is checked; a failed check keeps it locked and Send checks again.
     */
    private fun settleInterruptedSave() {
        val marker = SaveMarker.decode(savedState[COMPOSER_SAVING_KEY])
        if (marker == null) {
            savedState.remove<String>(COMPOSER_SAVING_KEY)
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
                // The send never landed: the text is still the owner's to send.
                savedState.remove<String>(COMPOSER_SAVING_KEY)
                _state.update { it.copy(saving = false, settling = false) }
                return@launch
            }
            savedId = id
            logged = false
            // A draft that was over the cap was not kept, so it is blank or older: only the text that was
            // saved (the marker's hash) can ask, never an older draft's handles.
            val kept = _state.value.text.trim()
            if (kept.isEmpty() || kept.hashCode() != marker.textHash) finish() else askAboutNewPeopleOrFinish(kept)
        }
    }

    /** Test seam: how a person is created (display name, handle). Defaults to the repository. */
    internal var createPerson: suspend (displayName: String, handle: String) -> DataResult<Long> =
        { name, handle -> people.create(name, handle) }

    /** Creates the person (which relinks earlier mentions). A failure stays on that handle's row. */
    fun addPerson(handle: String, displayName: String) {
        if (handle !in _state.value.pendingNewPeople) return
        val before = _state.getAndUpdate {
            if (handle in it.addingHandles) it
            else it.copy(addingHandles = it.addingHandles + handle, pendingErrors = it.pendingErrors - handle)
        }
        if (handle in before.addingHandles) return
        viewModelScope.launch {
            val failure: UiText? = try {
                when (val r = createPerson(displayName, handle)) {
                    is DataResult.Success -> null
                    is DataResult.Error -> personAddError(r.throwable)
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
        val s = _state.value
        // Nothing is asked: a late dismiss (the sheet closing as the answers finish) must not clear what was typed since.
        if (s.pendingNewPeople.isEmpty() || s.addingHandles.isNotEmpty()) return
        viewModelScope.launch { finish() }
    }

    private fun resolve(handle: String) {
        val left = _state.value.pendingNewPeople - handle
        if (left.isEmpty()) {
            viewModelScope.launch { finish() }
        } else {
            _state.update { it.copy(pendingNewPeople = left, addingHandles = it.addingHandles - handle, pendingErrors = it.pendingErrors - handle) }
        }
    }

    /** The row [id] has made its entrance: it is not named again (a stale id changes nothing). */
    fun entranceShown(id: Long) {
        _state.update { if (it.newestSaved == id) it.copy(newestSaved = null) else it }
    }

    /** [moment] has been shown (or answered): it is not shown again. A newer moment is left alone. */
    fun momentShown(moment: MomentUi) {
        _state.update { if (it.moment == moment) it.copy(moment = null) else it }
    }

    /** The moment's "Remind me"; it finishes even as the screen changes. */
    fun remindMe() {
        val moment = _state.value.moment ?: return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { moments.remindMe(moment) }
    }

    /** The moment's "Not now" (or swiping the offer away). */
    fun notNow() {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { moments.notNow() }
    }
}
