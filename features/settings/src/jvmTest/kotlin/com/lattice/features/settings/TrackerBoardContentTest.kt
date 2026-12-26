package com.lattice.features.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Records what the board screen asks for (#169). */
internal class RecordingBoardActions : TrackerBoardActions {
    val calls = mutableListOf<String>()
    val reorders = mutableListOf<List<Long>>()
    override fun clearError() {
        calls += "clear"
    }
    override fun add(draft: TrackerDraft, onDone: () -> Unit) {
        calls += "add"
    }
    override fun edit(id: Long, draft: TrackerDraft, onDone: () -> Unit) {
        calls += "edit $id"
    }

    /** Each reorder's callback, for a test to say whether it was saved. */
    val reorderSettled = mutableListOf<(Boolean) -> Unit>()
    override fun reorder(ids: List<Long>, onSettled: (saved: Boolean) -> Unit) {
        reorders += ids
        reorderSettled += onSettled
    }

    /** False makes every archive and restore fail: its callback never runs. */
    var archiveSaves = true
    override fun moveUp(id: Long) {
        calls += "up $id"
    }
    override fun moveDown(id: Long) {
        calls += "down $id"
    }
    override fun setOnBoard(id: Long, onBoard: Boolean) {
        calls += "onBoard $id $onBoard"
    }
    override fun archive(id: Long, archived: Boolean, onDone: () -> Unit) {
        calls += "archive $id $archived"
        if (archiveSaves) onDone()
    }
}

private const val DRAG_STEPS = 10

@OptIn(ExperimentalTestApi::class)
class TrackerBoardContentTest {
    private val names = listOf("Coffee", "Walk", "Sleep", "Water", "Gym", "Reading", "Tea", "Stretch", "Outside", "Piano")

    /** Invented trackers: ids from 1, [board] of them on the board, then [off] off it, then [archived] archived. */
    private fun state(board: Int, off: Int = 0, archived: Int = 0): TrackerBoardUiState {
        var id = 0L
        fun t(onBoard: Boolean, isArchived: Boolean): TrackerEntity {
            id++
            val name = names[((id - 1) % names.size).toInt()] + if (id > names.size) " $id" else ""
            return TrackerEntity(
                id = id,
                tag = "t$id",
                label = name,
                emoji = "⭐",
                kind = TrackerKind.TOGGLE,
                onBoard = onBoard,
                archived = isArchived,
                boardOrder = id.toInt(),
            )
        }
        return TrackerBoardUiState(
            board = List(board) { t(true, false) },
            offBoard = List(off) { t(false, false) },
            archived = List(archived) { t(off > 0, true) },
            loaded = true,
        )
    }

    private fun ComposeUiTest.board(state: TrackerBoardUiState, actions: TrackerBoardActions = RecordingBoardActions(), error: TrackerError? = null) {
        setContent { LatticeTheme { TrackerBoardContent(state, error, actions, onBack = {}) } }
    }

    private fun ComposeUiTest.row(id: Long): SemanticsNodeInteraction {
        onNodeWithTag("tracker-board-list").performScrollToNode(hasTestTag("tracker-row-$id"))
        return onNodeWithTag("tracker-row-$id")
    }

    @Test fun theCardsHoldTheirTrackers() = runComposeUiTest {
        board(state(board = 2, off = 1, archived = 1))
        onNodeWithText("On the entry page").assertExists()
        onNodeWithText("Drag to reorder. The first 7 show at once; the rest under \"N more\".").assertExists()
        onNodeWithContentDescription("Take Coffee off the entry page").assertExists()
        onNodeWithContentDescription("Take Walk off the entry page").assertExists()
        onNodeWithText("Not on the entry page").assertExists()
        onNodeWithContentDescription("Put Sleep on the entry page").assertExists()
        onNodeWithTag("tracker-handle-3", useUnmergedTree = true).assertDoesNotExist()
        // Archived: folded away until opened.
        onNodeWithText("Water").assertDoesNotExist()
        onNodeWithText("Archived (1)").performClick()
        row(4).assertExists()
        onNodeWithText("Restore").assertExists()
    }

    @Test fun theOffCardHidesWhenEmptyAndTheBoardSaysSo() = runComposeUiTest {
        board(state(board = 0))
        onNodeWithText("Not on the entry page").assertDoesNotExist()
        // Nothing below to put on from (feature review on #183).
        onNodeWithText("Nothing yet: add a tracker to put it on the entry page.").assertExists()
    }

    @Test fun anEmptyBoardWithTrackersBelowPointsThere() = runComposeUiTest {
        board(state(board = 0, off = 2))
        onNodeWithText("Nothing yet: put trackers on from below.").assertExists()
    }

    @Test fun theDividerShowsOnlyPastSeven() = runComposeUiTest {
        var s by mutableStateOf(state(board = 7))
        setContent { LatticeTheme { TrackerBoardContent(s, null, RecordingBoardActions(), onBack = {}) } }
        onNodeWithTag("tracker-more-divider").assertDoesNotExist()
        s = state(board = 9)
        waitForIdle()
        onNodeWithTag("tracker-board-list").performScrollToKey("more-divider")
        onNodeWithText("under \"2 more\"").assertExists()
        val divider = onNodeWithTag("tracker-more-divider").getBoundsInRoot()
        assertTrue(row(7).getBoundsInRoot().bottom <= divider.top)
        assertTrue(divider.bottom <= row(8).getBoundsInRoot().top)
    }

    /** Drags [id]'s handle down by [dy] px (plus the touch slop a drag spends first) in small steps, without lifting. */
    private fun ComposeUiTest.dragHandle(id: Long, dy: Float) {
        onNodeWithTag("tracker-handle-$id", useUnmergedTree = true).performTouchInput {
            down(center)
            val total = dy + viewConfiguration.touchSlop
            repeat(DRAG_STEPS) { moveBy(Offset(0f, total / DRAG_STEPS)) }
        }
    }

    private fun ComposeUiTest.release(id: Long) = onNodeWithTag("tracker-handle-$id", useUnmergedTree = true).performTouchInput { up() }

    private fun ComposeUiTest.middleOf(id: Long): Float = row(id).fetchSemanticsNode().boundsInRoot.center.y

    /** A drag moves rows live and saves once, on release, with the board's ids in their new order. */
    @Test fun aDragSavesTheBoardOrderOnce() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 3, off = 1), actions)
        dragHandle(1, middleOf(2) - middleOf(1) + 4f)
        waitForIdle()
        assertTrue(actions.reorders.isEmpty(), "nothing is saved mid-drag")
        assertTrue(middleOf(2) < middleOf(1), "the rows shift while dragging")
        release(1)
        waitForIdle()
        assertEquals(listOf(listOf(2L, 1L, 3L)), actions.reorders)
        // The dropped order stays shown until the stored board catches up.
        assertTrue(middleOf(2) < middleOf(1))
    }

    /** The "N more" divider is not a row: a drag passes it, and it stays after the 7th row. */
    @Test fun aDragAcrossTheDividerSwapsRows() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 9), actions)
        row(8)
        dragHandle(7, middleOf(8) - middleOf(7) + 4f)
        release(7)
        waitForIdle()
        assertEquals(listOf(listOf(1L, 2L, 3L, 4L, 5L, 6L, 8L, 7L, 9L)), actions.reorders)
        val divider = onNodeWithTag("tracker-more-divider").getBoundsInRoot()
        assertTrue(row(8).getBoundsInRoot().bottom <= divider.top, "the new 7th row is above the divider")
        assertTrue(divider.bottom <= row(7).getBoundsInRoot().top, "the new 8th row is below it")
    }

    /** Feature review on #183: a save that fails shows the stored order again. */
    @Test fun aFailedReorderShowsTheStoredOrderAgain() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 3), actions)
        dragHandle(1, middleOf(2) - middleOf(1) + 4f)
        release(1)
        waitForIdle()
        assertTrue(middleOf(2) < middleOf(1), "the dropped order shows while it saves")
        actions.reorderSettled.single()(false)
        waitForIdle()
        assertTrue(middleOf(1) < middleOf(2), "the unsaved order stayed")
    }

    /** CodeRabbit on #183: the first of two drags landing keeps the second's order on screen until its own save lands. */
    @Test fun anEarlierSaveKeepsALaterDragsOrder() = runComposeUiTest {
        val actions = RecordingBoardActions()
        var s by mutableStateOf(state(board = 3))
        setContent { LatticeTheme { TrackerBoardContent(s, null, actions, onBack = {}) } }
        fun stored(ids: List<Long>) = s.copy(board = ids.map { id -> s.board.single { it.id == id } })
        dragHandle(1, middleOf(2) - middleOf(1) + 4f)
        release(1)
        waitForIdle()
        dragHandle(1, middleOf(3) - middleOf(1) + 4f)
        release(1)
        waitForIdle()
        assertEquals(listOf(listOf(2L, 1L, 3L), listOf(2L, 3L, 1L)), actions.reorders)

        actions.reorderSettled[0](true)
        s = stored(listOf(2L, 1L, 3L))
        waitForIdle()
        assertTrue(middleOf(3) < middleOf(1), "the first save put the second drag back")

        actions.reorderSettled[1](true)
        s = stored(listOf(2L, 3L, 1L))
        waitForIdle()
        // Settled: the screen follows the stored board again.
        s = stored(listOf(1L, 2L, 3L))
        waitForIdle()
        assertTrue(middleOf(1) < middleOf(2) && middleOf(2) < middleOf(3), "a settled drag still held its order")
    }

    /** CodeRabbit on #183: an archive that fails keeps the sheet, and never says it worked. */
    @Test fun aFailedArchiveSaysNothingAndKeepsTheSheet() = runComposeUiTest {
        val actions = RecordingBoardActions().apply { archiveSaves = false }
        board(state(board = 2), actions)
        row(2).performClick()
        waitForIdle()
        onNodeWithText("Archive").performScrollTo().performClick()
        waitForIdle()
        assertEquals("archive 2 true", actions.calls.last())
        onNodeWithText("Edit tracker").assertExists()
        onNodeWithText("Walk archived").assertDoesNotExist()
    }

    /** Feature review on #183 (as #182): the board changing mid-drag drops the drag instead of saving or crashing. */
    @Test fun aBoardChangeDuringADragDropsTheDrag() = runComposeUiTest {
        val actions = RecordingBoardActions()
        var s by mutableStateOf(state(board = 4))
        setContent { LatticeTheme { TrackerBoardContent(s, null, actions, onBack = {}) } }
        val step = middleOf(4) - middleOf(3)
        // Up past the slop and one row, so 4 and 3 have really swapped before the board changes.
        onNodeWithTag("tracker-handle-4", useUnmergedTree = true).performTouchInput {
            down(center)
            val total = -(step * 1.2f + viewConfiguration.touchSlop)
            repeat(DRAG_STEPS) { moveBy(Offset(0f, total / DRAG_STEPS)) }
        }
        waitForIdle()
        assertTrue(middleOf(4) < middleOf(3), "the drag did not swap 4 and 3")
        // ⊖ on the first tracker lands mid-drag.
        s = s.copy(board = s.board.drop(1), offBoard = listOf(s.board.first().copy(onBoard = false)))
        waitForIdle()
        onNodeWithTag("tracker-handle-4", useUnmergedTree = true).performTouchInput {
            repeat(DRAG_STEPS) { moveBy(Offset(0f, -step / DRAG_STEPS)) }
            up()
        }
        waitForIdle()
        assertEquals(emptyList(), actions.reorders)
    }

    @Test fun aDragThatEndsWhereItStartedSavesNothing() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 3), actions)
        dragHandle(2, 6f)
        release(2)
        waitForIdle()
        assertTrue(actions.reorders.isEmpty())
    }

    @Test fun takeOffAndPutOn() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 2, off = 1), actions)
        onNodeWithContentDescription("Take Walk off the entry page").performClick()
        onNodeWithContentDescription("Put Sleep on the entry page").performClick()
        assertEquals(listOf("onBoard 2 false", "onBoard 3 true"), actions.calls)
    }

    @Test fun moveActionsExceptAtTheEnds() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 3), actions)
        fun labels(
            id: Long,
        ) = row(id).fetchSemanticsNode().config.getOrElse(androidx.compose.ui.semantics.SemanticsActions.CustomActions) { emptyList() }.map { it.label }
        assertEquals(listOf("Move down"), labels(1))
        assertEquals(listOf("Move up", "Move down"), labels(2))
        assertEquals(listOf("Move up"), labels(3))
        val middle = row(2).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        middle.first { it.label == "Move up" }.action()
        middle.first { it.label == "Move down" }.action()
        assertEquals(listOf("up 2", "down 2"), actions.calls)
    }

    @Test fun offBoardRowsHaveNoMoves() = runComposeUiTest {
        board(state(board = 1, off = 2))
        assertTrue(row(2).fetchSemanticsNode().config.getOrElse(SemanticsActions.CustomActions) { emptyList() }.isEmpty())
    }

    @Test fun aTapOnARowOpensTheSheet() = runComposeUiTest {
        board(state(board = 2, off = 1))
        row(3).performClick()
        waitForIdle()
        onNodeWithText("Edit tracker").assertExists()
        onNodeWithText("Can't change: your entries use #t3.").assertExists()
    }

    @Test fun addOpensAnEmptySheet() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 1), actions)
        onNodeWithTag("tracker-add").performClick()
        waitForIdle()
        assertEquals(listOf("clear"), actions.calls)
        onNodeWithText("What you type in an entry: #tag. It can't change later.").assertExists()
    }

    @Test fun archiveShowsUndo() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 2), actions)
        row(2).performClick()
        waitForIdle()
        onNodeWithText("Archive").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("Edit tracker").assertDoesNotExist()
        onNodeWithText("Walk archived").assertExists()
        assertEquals(listOf("clear", "archive 2 true"), actions.calls)
    }

    /** Feature review on #183: a second archive's message replaces the first's at once. */
    @Test fun aSecondArchiveReplacesTheFirstsMessage() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 3), actions)
        for (id in listOf(2L, 3L)) {
            row(id).performClick()
            waitForIdle()
            onNodeWithText("Archive").performScrollTo().performClick()
            waitForIdle()
        }
        onNodeWithText("Sleep archived").assertExists()
        onNodeWithText("Walk archived").assertDoesNotExist()
    }

    /** Undo restores it; archiving left on-board alone, so it returns to its own card. */
    @Test fun undoPutsAnArchivedTrackerBackInItsCard() = runComposeUiTest {
        val actions = RecordingBoardActions()
        var s by mutableStateOf(state(board = 1, off = 1))
        setContent { LatticeTheme { TrackerBoardContent(s, null, actions, onBack = {}) } }
        row(2).performClick()
        waitForIdle()
        onNodeWithText("Archive").performScrollTo().performClick()
        val piano = s.offBoard.single()
        s = s.copy(offBoard = emptyList(), archived = listOf(piano.copy(archived = true)))
        waitForIdle()
        onNodeWithText("Undo").performClick()
        assertEquals("archive 2 false", actions.calls.last())
        s = s.copy(offBoard = listOf(piano), archived = emptyList())
        waitForIdle()
        onNodeWithContentDescription("Put Walk on the entry page").assertExists()
        onNodeWithTag("tracker-handle-2", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun restoreFromTheFoldAndFromTheSheet() = runComposeUiTest {
        val actions = RecordingBoardActions()
        board(state(board = 1, archived = 1), actions)
        onNodeWithText("Archived (1)").performClick()
        row(2)
        onNodeWithText("Restore").performClick()
        row(2).performClick()
        waitForIdle()
        onNodeWithText("Edit tracker").assertExists()
        assertEquals(listOf("archive 2 false", "clear"), actions.calls)
    }

    @Test fun aFailedSaveSaysSo() = runComposeUiTest {
        board(state(board = 1), error = TrackerError.Other)
        onNodeWithText("Could not save the change. Try again.").assertExists()
    }

    /** At font scale 2 in a 360 dp box, a board row's ⊖ and handle keep their width inside the row. */
    @Test fun rowControlsKeepTheirWidthWithLargeText() = runComposeUiTest {
        val long = state(board = 1).let { s -> s.copy(board = s.board.map { it.copy(label = "A tracker with a rather long name indeed", unit = null) }) }
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                LatticeTheme { Box(Modifier.width(360.dp)) { TrackerBoardContent(long, null, RecordingBoardActions(), onBack = {}) } }
            }
        }
        val rowBounds = row(1).getBoundsInRoot()
        val minus = onNodeWithContentDescription("Take A tracker with a rather long name indeed off the entry page", useUnmergedTree = true).getBoundsInRoot()
        val handle = onAllNodesWithTag("tracker-handle-1", useUnmergedTree = true)[0].getBoundsInRoot()
        for (b in listOf(minus, handle)) {
            assertTrue(b.right - b.left > 0.dp, "$b")
            assertTrue(b.right <= rowBounds.right && b.left >= rowBounds.left, "$b in $rowBounds")
        }
    }
}
