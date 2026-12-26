package com.lattice.features.settings

import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalCoroutinesApi::class)
class TrackerBoardViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var trackers: TrackerRepository
    private lateinit var vm: TrackerBoardViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val viewModels = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        trackers = TrackerRepository(db)
        vm = viewModels.track(TrackerBoardViewModel(trackers))
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        // Waits for the view model's writes to stop before the database closes (#169).
        viewModels.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun id(tag: String): Long = await { trackers.all().first().single { it.tag == tag }.id }

    @Test fun reorderUpdatesBoard() {
        val board = await { vm.state.first { it.loaded }.board.map { it.id } }
        val dragged = listOf(board.last()) + board.dropLast(1) // drag the last tracker to the top
        vm.reorder(dragged)
        assertEquals(dragged, await { trackers.board().first { b -> b.map { it.id } == dragged } }.map { it.id })
        assertEquals(dragged, await { vm.state.first { s -> s.board.map { it.id } == dragged } }.board.map { it.id })
    }

    /** #207: the repository answers with an error now, and a dropped answer would look saved. */
    @Test fun aFailedSaveIsNeverReportedAsSaved() {
        val board = await { vm.state.first { it.loaded }.board.map { it.id } }
        await {
            db.useWriterConnection {
                it.execSQL("CREATE TRIGGER no_update BEFORE UPDATE ON trackers BEGIN SELECT RAISE(ABORT, 'refused'); END")
            }
        }
        fun assertRefused(write: () -> Unit) {
            vm.clearError()
            write()
            assertEquals(TrackerError.Other, await { vm.error.first { it != null } })
        }
        val saved = CompletableDeferred<Boolean>()
        assertRefused { vm.reorder(board.reversed()) { saved.complete(it) } }
        assertEquals(false, await { saved.await() })
        assertRefused { vm.archive(board.first()) { error("said it was archived") } }
        assertRefused { vm.moveDown(board.first()) }
        assertRefused { vm.setOnBoard(board.first(), false) }
        assertEquals(board, await { trackers.board().first() }.map { it.id })
    }

    /** Putting a tracker on the board moves it first: only that move is refused here, the row itself would save. */
    @Test fun aRefusedMoveOntoTheBoardStopsThere() {
        val walk = id("walk")
        vm.setOnBoard(walk, false)
        val before = await { trackers.all().first { all -> all.none { it.id == walk && it.onBoard } } }
        await {
            db.useWriterConnection {
                it.execSQL(
                    "CREATE TRIGGER no_move BEFORE UPDATE ON trackers WHEN NEW.board_order <> OLD.board_order " +
                        "BEGIN SELECT RAISE(ABORT, 'refused'); END",
                )
            }
        }
        vm.setOnBoard(walk, true)
        assertEquals(TrackerError.Other, await { vm.error.first { it != null } })
        vm.clearError()
        vm.edit(walk, TrackerDraft(tag = "", label = "Walk", emoji = "🚶", kind = TrackerKind.TOGGLE, unit = null, onBoard = true)) {
            error("said it was saved")
        }
        assertEquals(TrackerError.Other, await { vm.error.first { it != null } })
        assertEquals(before, await { trackers.all().first() })
    }

    @Test fun cannotAddDuplicateTag() {
        vm.add(TrackerDraft(tag = "coffee", label = "More coffee", emoji = "☕", kind = TrackerKind.COUNT, unit = null, onBoard = true))
        assertEquals(TrackerError.TagTaken, await { vm.error.first { it != null } })
        assertEquals(1, await { trackers.all().first() }.count { it.tag == "coffee" })
    }

    @Test fun addPutsTrackerLastOnBoard() {
        val done = CompletableDeferred<Unit>()
        vm.add(TrackerDraft(tag = " Sauna ", label = "Sauna", emoji = "🧖", kind = TrackerKind.VALUE, unit = "min", onBoard = true)) { done.complete(Unit) }
        await { done.await() }
        val board = await { trackers.board().first { b -> b.any { it.tag == "sauna" } } }
        assertEquals("sauna", board.last().tag)
        assertEquals("min", board.last().unit)
        assertNull(vm.error.value)
    }

    @Test fun addRejectsBadInputBeforeSaving() {
        vm.add(TrackerDraft(tag = "two words", label = "X", emoji = "x", kind = TrackerKind.TOGGLE, unit = null, onBoard = true))
        assertEquals(TrackerError.InvalidTag, vm.error.value)
        vm.add(TrackerDraft(tag = "ok", label = "  ", emoji = "x", kind = TrackerKind.TOGGLE, unit = null, onBoard = true))
        assertEquals(TrackerError.BlankLabel, vm.error.value)
        assertFalse(await { trackers.all().first() }.any { it.tag == "ok" })
    }

    @Test fun editChangesFieldsButKeepsTag() {
        val sleep = id("sleep")
        vm.edit(sleep, TrackerDraft(tag = "ignored", label = "Rest", emoji = "🛌", kind = TrackerKind.COUNT, unit = null, onBoard = false))
        val t = await { trackers.all().first { all -> all.single { it.id == sleep }.label == "Rest" } }.single { it.id == sleep }
        assertEquals("sleep", t.tag)
        assertEquals("🛌", t.emoji)
        assertEquals(TrackerKind.COUNT, t.kind)
        assertNull(t.unit)
        assertFalse(t.onBoard)
        assertFalse(await { trackers.board().first() }.any { it.id == sleep })
    }

    @Test fun moveUpAndDownSwapNeighbours() {
        val before = await { vm.state.first { it.loaded }.board.map { it.id } }
        vm.moveUp(before[1])
        val swapped = listOf(before[1], before[0]) + before.drop(2)
        assertEquals(swapped, await { vm.state.first { s -> s.board.map { it.id } == swapped } }.board.map { it.id })
        vm.moveDown(before[1])
        assertEquals(before, await { vm.state.first { s -> s.board.map { it.id } == before } }.board.map { it.id })
    }

    @Test fun archiveMovesTrackerOffTheBoard() {
        val meds = id("meds")
        vm.archive(meds)
        val s = await { vm.state.first { st -> st.archived.any { it.id == meds } } }
        assertFalse(s.board.any { it.id == meds })
        assertFalse(await { trackers.board().first() }.any { it.id == meds })
        vm.archive(meds, archived = false)
        assertTrue(await { vm.state.first { st -> (st.board + st.offBoard).any { it.id == meds } } }.archived.isEmpty())
    }

    private fun board(): List<Long> = await { vm.state.first { it.loaded } }.board.map { it.id }

    /** The two cards: on the board and not, each in board order; archived trackers in neither (#169). */
    @Test fun theCardsSplitByOnBoard() {
        val meds = id("meds")
        vm.setOnBoard(meds, false)
        val s = await { vm.state.first { st -> st.offBoard.any { it.id == meds } } }
        assertTrue(s.board.all { it.onBoard && !it.archived })
        assertTrue(s.offBoard.all { !it.onBoard && !it.archived })
        assertFalse(s.board.any { it.id == meds })
        assertEquals(s.board.map { it.boardOrder }.sorted(), s.board.map { it.boardOrder })
    }

    @Test fun takeOffKeepsItsOrder() {
        val before = board()
        val order = await { trackers.all().first() }.single { it.id == before[1] }.boardOrder
        vm.setOnBoard(before[1], false)
        val s = await { vm.state.first { st -> st.offBoard.any { it.id == before[1] } } }
        assertEquals(order, s.offBoard.single { it.id == before[1] }.boardOrder)
        assertEquals(before - before[1], s.board.map { it.id })
    }

    /** Two quick ⊕ taps land in the order tapped (one write at a time). */
    @Test fun twoQuickPutOnsLandInTapOrder() {
        val before = board()
        vm.setOnBoard(before[0], false)
        vm.setOnBoard(before[1], false)
        await { vm.state.first { st -> st.offBoard.map { it.id }.containsAll(before.take(2)) } }
        vm.setOnBoard(before[1], true)
        vm.setOnBoard(before[0], true)
        val expected = before.drop(2) + before[1] + before[0]
        assertEquals(expected, await { vm.state.first { st -> st.offBoard.isEmpty() } }.board.map { it.id })
    }

    /** Two quick TalkBack moves both apply (each builds on the stored order). */
    @Test fun twoQuickMovesBothApply() {
        val before = board()
        vm.moveUp(before[2])
        vm.moveUp(before[2])
        val expected = listOf(before[2], before[0], before[1]) + before.drop(3)
        assertEquals(expected, await { vm.state.first { st -> st.board.map { it.id } == expected } }.board.map { it.id })
    }

    /** ⊕ puts a tracker at the end of the board, never back in the slot it had before it came off. */
    @Test fun putOnLandsAtTheEndEvenFromAnEarlierSlot() {
        val before = board()
        vm.setOnBoard(before[0], false)
        await { vm.state.first { st -> st.offBoard.any { it.id == before[0] } } }
        vm.setOnBoard(before[0], true)
        val expected = before.drop(1) + before[0]
        assertEquals(expected, await { vm.state.first { st -> st.board.map { it.id } == expected } }.board.map { it.id })
    }

    /** The sheet's switch turned on (from off) lands the tracker at the end, as ⊕ does. */
    @Test fun theSwitchTurnedOnLandsAtTheEnd() {
        val before = board()
        vm.setOnBoard(before[0], false)
        val off = await { vm.state.first { st -> st.offBoard.any { it.id == before[0] } } }.offBoard.single { it.id == before[0] }
        vm.edit(off.id, TrackerDraft(off.tag, off.label, off.emoji, off.kind, off.unit, onBoard = true))
        val expected = before.drop(1) + before[0]
        assertEquals(expected, await { vm.state.first { st -> st.board.map { it.id } == expected } }.board.map { it.id })
        // An edit that leaves it on the board keeps its place.
        val t = await { vm.state.first { it.loaded } }.board[2]
        vm.edit(t.id, TrackerDraft(t.tag, "Renamed", t.emoji, t.kind, t.unit, onBoard = true))
        val after = await { vm.state.first { st -> st.board.any { it.label == "Renamed" } } }
        assertEquals(expected, after.board.map { it.id })
    }

    /** Restore puts a tracker back in the card it came from, at its old place when nothing was reordered. */
    @Test fun restoreReturnsToItsCardAndPlace() {
        val before = board()
        vm.setOnBoard(before[0], false)
        vm.setOnBoard(before[1], false)
        val offBefore = await { vm.state.first { st -> st.offBoard.size == 2 } }.offBoard.map { it.id }
        vm.archive(offBefore[0])
        await { vm.state.first { st -> st.archived.any { it.id == offBefore[0] } } }
        vm.archive(offBefore[0], archived = false)
        assertEquals(offBefore, await { vm.state.first { st -> st.offBoard.size == 2 } }.offBoard.map { it.id })
        val onBefore = board()
        vm.archive(onBefore[2])
        await { vm.state.first { st -> st.archived.any { it.id == onBefore[2] } } }
        vm.archive(onBefore[2], archived = false)
        assertEquals(onBefore, await { vm.state.first { st -> st.board.map { it.id } == onBefore } }.board.map { it.id })
    }

    /** Each repository refusal maps to its own tracker error. */
    @Test fun aRefusalMapsByItsCode() {
        fun refused(p: InputProblem) = DataResult.Error(AppError.ValidationError.Refused(p)).trackerErrorOrNull()
        assertEquals(TrackerError.InvalidTag, refused(InputProblem.TRACKER_TAG_INVALID))
        assertEquals(TrackerError.BlankLabel, refused(InputProblem.TRACKER_LABEL_BLANK))
        assertEquals(TrackerError.Other, refused(InputProblem.NAME_BLANK))
        assertEquals(TrackerError.TagTaken, DataResult.Error(AppError.ValidationError.TagTaken("tea")).trackerErrorOrNull())
    }
}
