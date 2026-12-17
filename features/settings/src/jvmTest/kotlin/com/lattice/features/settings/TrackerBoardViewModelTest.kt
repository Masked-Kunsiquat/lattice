package com.lattice.features.settings

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TrackerBoardViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var trackers: TrackerRepository
    private lateinit var vm: TrackerBoardViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        trackers = TrackerRepository(db)
        vm = TrackerBoardViewModel(trackers)
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        scope.cancel()
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun id(tag: String): Long = await { trackers.all().first().single { it.tag == tag }.id }

    @Test fun reorderUpdatesBoard() {
        val board = await { vm.state.first { it.loaded }.active.map { it.id } }
        val dragged = listOf(board.last()) + board.dropLast(1) // drag the last tracker to the top
        vm.reorder(dragged)
        assertEquals(dragged, await { trackers.board().first { b -> b.map { it.id } == dragged } }.map { it.id })
        assertEquals(dragged, await { vm.state.first { s -> s.active.map { it.id } == dragged } }.active.map { it.id })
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
        vm.edit(sleep, label = "Rest", emoji = "🛌", kind = TrackerKind.COUNT, unit = null, onBoard = false)
        val t = await { trackers.all().first { all -> all.single { it.id == sleep }.label == "Rest" } }.single { it.id == sleep }
        assertEquals("sleep", t.tag)
        assertEquals("🛌", t.emoji); assertEquals(TrackerKind.COUNT, t.kind); assertNull(t.unit); assertFalse(t.onBoard)
        assertFalse(await { trackers.board().first() }.any { it.id == sleep })
    }

    @Test fun moveUpAndDownSwapNeighbours() {
        val before = await { vm.state.first { it.loaded }.active.map { it.id } }
        vm.moveUp(before[1])
        val swapped = listOf(before[1], before[0]) + before.drop(2)
        assertEquals(swapped, await { vm.state.first { s -> s.active.map { it.id } == swapped } }.active.map { it.id })
        vm.moveDown(before[1])
        assertEquals(before, await { vm.state.first { s -> s.active.map { it.id } == before } }.active.map { it.id })
    }

    @Test fun archiveMovesTrackerOffTheBoard() {
        val meds = id("meds")
        vm.archive(meds)
        val s = await { vm.state.first { st -> st.archived.any { it.id == meds } } }
        assertFalse(s.active.any { it.id == meds })
        assertFalse(await { trackers.board().first() }.any { it.id == meds })
        vm.archive(meds, archived = false)
        assertTrue(await { vm.state.first { st -> st.active.any { it.id == meds } } }.archived.isEmpty())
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
