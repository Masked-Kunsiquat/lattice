package com.lattice.features.journal.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.util.DataResult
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
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
)

private const val RECENT_PEOPLE = 8

class CheckInViewModel(
    private val journal: JournalRepository,
    trackers: TrackerRepository,
    people: PeopleRepository,
) : ViewModel() {

    private val form = MutableStateFlow(Form())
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
            canSave = f.face != null && !f.saving,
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

    fun save() {
        val f = form.value
        val face = f.face ?: return
        if (f.saving || f.saved) return
        form.update { it.copy(saving = true, error = null) }
        val draft = CheckInDraft(
            mood = Mood(face.valence, f.energy?.energy),
            taps = f.taps.map { (id, v) -> TrackerTap(id, v) },
            with = f.with.map { (id, mode) -> WithPerson(id, mode) },
            note = f.note.trim(),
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
