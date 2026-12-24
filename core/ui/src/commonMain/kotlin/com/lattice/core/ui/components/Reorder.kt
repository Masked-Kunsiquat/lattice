package com.lattice.core.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.lattice.core.ui.platform.reducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** A finished drag: [key] went from index [from] to index [to] of its section's keys. */
data class ReorderMove<K>(val key: K, val from: Int, val to: Int)

/**
 * Drag to reorder one section of a `LazyColumn` (#170): the rows whose lazy item keys are the
 * section's keys. Built in-house (no dependency). While a drag runs, [order] is the section's live
 * order (draw the rows from it) and the dragged row follows the finger ([offsetOf]); nothing is
 * saved until the drag ends, which reports one [ReorderMove] (or none, when the row ended where it
 * started). Only the section's own rows are swap targets, so a drag never leaves its section.
 * Use [reorderHandle] on the row's handle and [reorderItem] on each row of the section.
 */
@Stable
class ReorderState<K : Any>(val listState: LazyListState) {
    /** The row being dragged; null when no drag runs. */
    var draggedKey: K? by mutableStateOf(null)
        private set

    /** The section's order while a drag runs; null otherwise. */
    var order: List<K>? by mutableStateOf(null)
        private set

    private var startIndex = -1
    private var initialOffset = 0
    private var draggedSize = 0
    private var delta by mutableFloatStateOf(0f)

    private fun info(key: Any): LazyListItemInfo? = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    /** Where the dragged row's top is drawn now, in the list's coordinates (stays under the finger through scrolls and swaps). */
    private val draggedTop: Float get() = initialOffset + delta

    /** How far from its laid-out place to draw [key]'s row: the finger's travel for the dragged row, 0 for any other. */
    fun offsetOf(key: K): Float {
        if (key != draggedKey) return 0f
        val item = info(key) ?: return 0f
        return draggedTop - item.offset
    }

    /** Starts dragging [key] among [keys] (the section's keys in their stored order); ignored when [key] is not laid out or not one of them. */
    fun start(key: K, keys: List<K>) {
        val item = info(key) ?: return
        val index = keys.indexOf(key)
        if (index < 0) return
        startIndex = index
        initialOffset = item.offset
        draggedSize = item.size
        delta = 0f
        order = keys
        draggedKey = key
    }

    /**
     * Moves the dragged row by [dy] and swaps it past each section neighbour whose middle it has
     * crossed. Comparing with neighbours' middles keeps a swap stable before the list lays out
     * again: the row just passed is still on the passed side.
     */
    fun dragBy(dy: Float) {
        val key = draggedKey ?: return
        var current = order ?: return
        delta += dy
        val middle = draggedTop + draggedSize / 2f
        while (true) {
            val index = current.indexOf(key)
            val next = current.getOrNull(index + 1)?.let(::info)
            val previous = current.getOrNull(index - 1)?.let(::info)
            current = when {
                next != null && middle > next.offset + next.size / 2f -> current.moved(index, index + 1)
                previous != null && middle < previous.offset + previous.size / 2f -> current.moved(index, index - 1)
                else -> break
            }
        }
        order = current
    }

    /** Ends the drag: the move it made, or null when the row ended where it started (or no drag ran). */
    fun end(): ReorderMove<K>? {
        val key = draggedKey
        val final = order
        cancel()
        if (key == null || final == null) return null
        val to = final.indexOf(key)
        return if (to == startIndex) null else ReorderMove(key, startIndex, to)
    }

    /** Drops the drag without a move. */
    fun cancel() {
        draggedKey = null
        order = null
        delta = 0f
    }

    /** How far to scroll per frame now: toward the edge the dragged row is within [edge] px of, else 0. */
    private fun edgeStep(edge: Float, speed: Float): Float {
        if (draggedKey == null) return 0f
        val layout = listState.layoutInfo
        return when {
            draggedTop + draggedSize > layout.viewportEndOffset - edge -> speed
            draggedTop < layout.viewportStartOffset + edge -> -speed
            else -> 0f
        }
    }

    /**
     * Scrolls at a constant speed while the dragged row is near the list's top or bottom edge, until
     * the list can't scroll further. It asks for frames only then, so a held drag elsewhere is idle.
     */
    internal suspend fun autoScroll(edge: Float, speed: Float) {
        snapshotFlow { edgeStep(edge, speed) }.collectLatest { step ->
            if (step == 0f) return@collectLatest
            while (true) {
                withFrameNanos { }
                if (listState.scrollBy(step) == 0f) break
                dragBy(0f)
            }
        }
    }
}

private fun <K> List<K>.moved(from: Int, to: Int): List<K> = toMutableList().apply { add(to, removeAt(from)) }

@Composable
fun <K : Any> rememberReorderState(listState: LazyListState): ReorderState<K> = remember(listState) { ReorderState(listState) }

/** How near the list's edge a dragged row starts it scrolling, and how fast (per frame). */
private val AutoScrollEdge = 48.dp
private val AutoScrollSpeed = 6.dp

/**
 * The drag handle of [key]'s row: a drag that starts here moves the row among [keys] (the
 * section's keys in their stored order), and [onMove] runs once on release when the order changed.
 * A drag held near the list's top or bottom edge scrolls it.
 */
@Composable
fun <K : Any> Modifier.reorderHandle(state: ReorderState<K>, key: K, keys: List<K>, onMove: (ReorderMove<K>) -> Unit): Modifier {
    val currentKeys by rememberUpdatedState(keys)
    val currentOnMove by rememberUpdatedState(onMove)
    return pointerInput(state, key) {
        val edge = AutoScrollEdge.toPx()
        val speed = AutoScrollSpeed.toPx()
        coroutineScope {
            var scrolling: Job? = null
            detectDragGestures(
                onDragStart = {
                    state.start(key, currentKeys)
                    scrolling = launch { state.autoScroll(edge, speed) }
                },
                onDrag = { change, amount ->
                    change.consume()
                    state.dragBy(amount.y)
                },
                onDragEnd = {
                    scrolling?.cancel()
                    state.end()?.let { currentOnMove(it) }
                },
                onDragCancel = {
                    scrolling?.cancel()
                    state.cancel()
                },
            )
        }
    }
}

/**
 * For each row of the section: the dragged row is drawn at its offset above the others (lifted
 * with a shadow, unless reduced motion is on); the others glide to their new places (they jump
 * under reduced motion).
 */
@Composable
fun <K : Any> LazyItemScope.reorderItem(state: ReorderState<K>, key: K): Modifier {
    val reduced = reducedMotion()
    return if (state.draggedKey == key) {
        Modifier.zIndex(1f).graphicsLayer {
            translationY = state.offsetOf(key)
            if (!reduced) shadowElevation = LiftedElevation.toPx()
        }
    } else {
        Modifier.animateItem(
            fadeInSpec = null,
            placementSpec = if (reduced) null else spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold),
            fadeOutSpec = null,
        )
    }
}

private val LiftedElevation = 8.dp
