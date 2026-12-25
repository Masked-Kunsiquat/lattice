package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.repository.isTokenName
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import com.lattice.core.data.util.getOrThrow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the add/edit form holds. [tag] is used only when adding; an edit never renames a tag. */
data class TrackerDraft(
    val tag: String,
    val label: String,
    val emoji: String,
    val kind: TrackerKind,
    val unit: String?,
    val onBoard: Boolean,
)

/** Why a tracker change was rejected. */
sealed interface TrackerError {
    data object InvalidTag : TrackerError
    data object TagTaken : TrackerError
    data object BlankLabel : TrackerError
    data object Other : TrackerError
}

/**
 * The board's two cards and the fold, each in board order: [board] is what the check-in shows
 * (on the board, not archived), [offBoard] the unarchived trackers kept off it.
 */
data class TrackerBoardUiState(
    val board: List<TrackerEntity> = emptyList(),
    val offBoard: List<TrackerEntity> = emptyList(),
    val archived: List<TrackerEntity> = emptyList(),
    val loaded: Boolean = false,
)

/** What the tracker board screen asks of its view model (a fake in screen tests). */
interface TrackerBoardActions {
    fun clearError()
    fun add(draft: TrackerDraft, onDone: () -> Unit = {})

    /** Saves the sheet's [draft] over tracker [id] (its tag is ignored). */
    fun edit(id: Long, draft: TrackerDraft, onDone: () -> Unit = {})

    /** Saves [ids] as the board's order; [onSettled] says whether it was saved, before any later write starts. */
    fun reorder(ids: List<Long>, onSettled: (saved: Boolean) -> Unit = {})
    fun moveUp(id: Long)
    fun moveDown(id: Long)
    fun setOnBoard(id: Long, onBoard: Boolean)

    /** Archives or restores tracker [id]; [onDone] runs only once it is saved. */
    fun archive(id: Long, archived: Boolean = true, onDone: () -> Unit = {})
}

/** The tracker board editor: add, edit, reorder and archive. */
class TrackerBoardViewModel(private val trackers: TrackerRepository) : ViewModel(), TrackerBoardActions {
    val state: StateFlow<TrackerBoardUiState> = trackers.all()
        .map { all ->
            val (archived, active) = all.partition { it.archived }
            val (board, offBoard) = active.partition { it.onBoard }
            TrackerBoardUiState(board, offBoard, archived, loaded = true)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrackerBoardUiState())

    /**
     * One write at a time, in the order asked (feature review on #183): two quick ⊕ taps
     * or moves would otherwise each read the order before the other's write landed.
     */
    private val writes = Mutex()

    private fun write(block: suspend () -> Unit) = viewModelScope.launch { writes.withLock { block() } }

    private val _error = MutableStateFlow<TrackerError?>(null)
    val error: StateFlow<TrackerError?> = _error.asStateFlow()

    override fun clearError() {
        _error.value = null
    }

    /** Adds a tracker at the end of the order; [onDone] runs on success, otherwise [error] says why. */
    override fun add(draft: TrackerDraft, onDone: () -> Unit) {
        _error.value = when {
            !isTokenName(draft.tag.trim().removePrefix("#").lowercase()) -> TrackerError.InvalidTag
            draft.label.isBlank() -> TrackerError.BlankLabel
            else -> null
        }
        if (_error.value != null) return
        write {
            val last = trackers.all().first().maxOfOrNull { it.boardOrder } ?: -1
            val result = trackers.upsert(
                TrackerEntity(
                    tag = draft.tag.trim().removePrefix("#"),
                    label = draft.label.trim(),
                    emoji = draft.emoji.trim(),
                    kind = draft.kind,
                    unit = draft.unit.normalizedUnit(draft.kind),
                    onBoard = draft.onBoard,
                    boardOrder = last + 1,
                ),
            )
            _error.value = result.trackerErrorOrNull()
            if (result is DataResult.Success) onDone()
        }
    }

    override fun edit(id: Long, draft: TrackerDraft, onDone: () -> Unit) =
        edit(id, draft.label, draft.emoji, draft.kind, draft.unit, draft.onBoard, onDone)

    /**
     * Changes label, emoji, kind, unit and on-board; the tag stays, so text tokens keep matching.
     * A tracker going onto the board lands at its end, as [setOnBoard] puts it.
     */
    fun edit(
        id: Long,
        label: String,
        emoji: String,
        kind: TrackerKind,
        unit: String?,
        onBoard: Boolean,
        onDone: () -> Unit = {},
    ) {
        if (label.isBlank()) {
            _error.value = TrackerError.BlankLabel
            return
        }
        _error.value = null
        write {
            val before = trackers.all().first().firstOrNull { it.id == id }
            if (before == null) {
                _error.value = TrackerError.Other
                return@write
            }
            // A failed move stops the edit: saving it anyway would put it on the board at its old slot.
            if (onBoard && !before.onBoard && !guarded { trackers.reorder(endOfBoard(id)).getOrThrow() }) return@write
            // Read again: the row is written whole, and a reorder changed its board_order.
            val current = trackers.all().first().firstOrNull { it.id == id } ?: before
            val result = trackers.upsert(
                current.copy(
                    label = label.trim(),
                    emoji = emoji.trim(),
                    kind = kind,
                    unit = unit.normalizedUnit(kind),
                    onBoard = onBoard,
                ),
            )
            _error.value = result.trackerErrorOrNull()
            if (result is DataResult.Success) onDone()
        }
    }

    /**
     * Saves [ids] as the new order (the drag result). Trackers not in [ids] keep their relative
     * order after them, so a partial list never leaves two trackers on one position.
     */
    override fun reorder(ids: List<Long>, onSettled: (saved: Boolean) -> Unit) {
        write {
            val saved = guarded {
                val rest = trackers.all().first().map { it.id }.filter { it !in ids }
                trackers.reorder(ids.distinct() + rest).getOrThrow()
            }
            onSettled(saved)
        }
    }

    /**
     * Takes a tracker off the board (it keeps its order, so it sits where it was among the others
     * off it) or puts it on at the end of the board (⊖ and ⊕; each undoes the other).
     */
    override fun setOnBoard(id: Long, onBoard: Boolean) {
        write {
            guarded {
                val before = trackers.all().first().firstOrNull { it.id == id } ?: return@guarded
                if (before.onBoard == onBoard) return@guarded
                // Moved to the end first, so the tracker never shows at its old board slot.
                if (onBoard) trackers.reorder(endOfBoard(id)).getOrThrow()
                // Read again: the row is written whole, and the reorder changed its board_order.
                val current = trackers.all().first().firstOrNull { it.id == id } ?: return@guarded
                val result = trackers.upsert(current.copy(onBoard = onBoard))
                if (result is DataResult.Error) _error.value = result.trackerErrorOrNull()
            }
        }
    }

    /** Every tracker's id in order with [id] moved just after the board's last tracker. */
    private suspend fun endOfBoard(id: Long): List<Long> {
        val all = trackers.all().first()
        val boardIds = all.filter { it.onBoard && !it.archived && it.id != id }.map { it.id }
        return boardIds + id + all.map { it.id }.filter { it != id && it !in boardIds }
    }

    /** Moves a board tracker one place up. */
    override fun moveUp(id: Long) = move(id, -1)

    /** Moves a board tracker one place down. */
    override fun moveDown(id: Long) = move(id, +1)

    /** Reads the stored board inside the write lock, so a second quick move builds on the first. */
    private fun move(id: Long, by: Int) {
        write {
            guarded {
                val all = trackers.all().first()
                val ids = all.filter { it.onBoard && !it.archived }.map { it.id }.toMutableList()
                val from = ids.indexOf(id)
                val to = from + by
                if (from < 0 || to !in ids.indices) return@guarded
                ids[from] = ids[to].also { ids[to] = ids[from] }
                trackers.reorder(ids + all.map { it.id }.filter { it !in ids }).getOrThrow()
            }
        }
    }

    /** Archives (or restores) a tracker. Its history keeps resolving; it leaves the board. */
    override fun archive(id: Long, archived: Boolean, onDone: () -> Unit) {
        write { if (guarded { trackers.setArchived(id, archived).getOrThrow() }) onDone() }
    }

    /**
     * Runs [block]; false (and the board's error line) if it threw. The line from an earlier failure
     * is cleared first, so a write that goes through takes it away (one that fails sets it again).
     */
    private suspend fun guarded(block: suspend () -> Unit): Boolean = try {
        if (_error.value == TrackerError.Other) _error.value = null
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        _error.value = TrackerError.Other
        false
    }
}

/** A unit only means something for counts and values; blank means none. */
private fun String?.normalizedUnit(kind: TrackerKind): String? =
    if (kind == TrackerKind.TOGGLE) null else this?.trim()?.takeIf { it.isNotEmpty() }

internal fun DataResult<*>.trackerErrorOrNull(): TrackerError? = when (this) {
    is DataResult.Success, DataResult.Loading -> null

    is DataResult.Error -> when (val e = throwable) {
        is AppError.ValidationError.TagTaken -> TrackerError.TagTaken

        is AppError.ValidationError.Refused -> when (e.problem) {
            InputProblem.TRACKER_TAG_INVALID -> TrackerError.InvalidTag
            InputProblem.TRACKER_LABEL_BLANK -> TrackerError.BlankLabel
            else -> TrackerError.Other
        }

        else -> TrackerError.Other
    }
}
