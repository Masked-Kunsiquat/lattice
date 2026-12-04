package com.lattice.features.journal.entry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PersonRef
import com.lattice.core.data.model.TrackerUse
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    val saving: Boolean = false,
    /** True once everything is done (saved, and any unknown-handle prompt answered). */
    val saved: Boolean = false,
    val deleted: Boolean = false,
    /** Lowercase handles in the saved text that match no person; the sheet asks about each. */
    val pendingNewPeople: Set<String> = emptySet(),
    val pendingError: String? = null,
    val error: String? = null,
) {
    val canSave: Boolean get() = loaded && !saving && !saved && (text.isNotBlank() || mood != null)
}

class EntryEditorViewModel(
    private val journal: JournalRepository,
    private val people: PeopleRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val _state = MutableStateFlow(EntryEditorUiState())
    val state: StateFlow<EntryEditorUiState> = _state.asStateFlow()

    private var started = false
    private var entryId: Long? = null

    /** Opens a new entry (null) or an existing one. Only the first call counts, so recomposition is harmless. */
    fun load(id: Long?) {
        if (started) return
        started = true
        entryId = id
        if (id == null) {
            _state.update { it.copy(loaded = true, isNew = true, occurredAt = clock.now(), zone = clock.timeZone()) }
            return
        }
        viewModelScope.launch {
            val item = journal.item(id).first()
            _state.update {
                if (item == null) {
                    it.copy(loaded = true, notFound = true, zone = clock.timeZone())
                } else {
                    it.copy(
                        loaded = true,
                        isNew = false,
                        isCheckIn = item.kind == EntryKind.CHECKIN,
                        text = item.text,
                        mood = item.mood,
                        occurredAt = item.occurredAt,
                        zone = clock.timeZone(),
                        trackers = item.trackers,
                        withPeople = item.withPeople,
                    )
                }
            }
        }
    }

    fun setText(text: String) = _state.update { it.copy(text = text) }

    fun setMood(mood: Mood) = _state.update { it.copy(mood = mood) }

    /** No-op for a check-in: it always has a mood. */
    fun clearMood() = _state.update { if (it.isCheckIn) it else it.copy(mood = null) }

    fun setOccurredAt(at: Instant) = _state.update { it.copy(occurredAt = at) }

    fun save() {
        val s = _state.value
        if (!s.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        val draft = EntryDraft(text = s.text.trim(), mood = s.mood, occurredAt = s.occurredAt)
        viewModelScope.launch {
            val result = journal.saveEntry(entryId, draft)
            if (result !is DataResult.Success) {
                _state.update { it.copy(saving = false, error = "Couldn't save. Please try again.") }
                return@launch
            }
            // From here on, saving again edits this entry rather than adding a second one.
            entryId = result.data
            val unknown = journal.unknownHandles(draft.text)
            _state.update {
                if (unknown.isEmpty()) it.copy(saving = false, saved = true)
                else it.copy(saving = false, pendingNewPeople = unknown, pendingError = null)
            }
        }
    }

    /** Creates the person (which relinks earlier mentions). A failure stays in the sheet. */
    fun addPerson(handle: String, displayName: String) {
        viewModelScope.launch {
            when (val r = people.create(displayName, handle)) {
                is DataResult.Success -> resolve(handle)
                is DataResult.Error -> _state.update { it.copy(pendingError = describe(r.throwable)) }
                else -> Unit
            }
        }
    }

    /** "Not now": leaves the handle as plain text. */
    fun skipPerson(handle: String) = resolve(handle)

    private fun resolve(handle: String) = _state.update {
        val left = it.pendingNewPeople - handle
        it.copy(pendingNewPeople = left, pendingError = null, saved = left.isEmpty())
    }

    fun delete() {
        val id = entryId ?: return
        viewModelScope.launch {
            when (journal.delete(id)) {
                is DataResult.Success -> _state.update { it.copy(deleted = true) }
                else -> _state.update { it.copy(error = "Couldn't delete. Please try again.") }
            }
        }
    }

    private fun describe(e: Throwable): String = when (e) {
        is AppError.ValidationError.InvalidInput -> e.message
        else -> "Couldn't add this person. Please try again."
    }
}
