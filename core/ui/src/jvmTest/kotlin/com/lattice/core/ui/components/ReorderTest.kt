package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Drag to reorder one section of a lazy list (#170): live order, one move on release, never outside the section. */
@OptIn(ExperimentalTestApi::class)
class ReorderTest {
    private val rowHeight = 50.dp
    private lateinit var state: ReorderState<Int>
    private lateinit var list: LazyListState
    private val moves = mutableListOf<ReorderMove<Int>>()

    /** A "head" item, rows keyed by [keys] (each with a handle), then a "foot" item; [height] limits the list. */
    private fun ComposeUiTest.showList(keys: List<Int> = listOf(1, 2, 3, 4), height: Int? = null) {
        setContent {
            LatticeTheme {
                list = rememberLazyListState()
                state = rememberReorderState(list)
                LazyColumn(state = list, modifier = if (height == null) Modifier else Modifier.height(height.dp)) {
                    item(key = "head") { Text("Head", Modifier.height(rowHeight)) }
                    items(state.order ?: keys, key = { it }) { key ->
                        Row(reorderItem(state, key).fillMaxWidth().height(rowHeight)) {
                            Text("Row $key", Modifier.weight(1f))
                            Box(Modifier.size(40.dp).testTag("handle-$key").reorderHandle(state, key, keys) { moves += it })
                        }
                    }
                    item(key = "foot") { Text("Foot", Modifier.height(rowHeight)) }
                }
            }
        }
    }

    /** Moves the pressed finger by [rows] rows in small steps, plus the touch slop a drag spends before it starts. */
    private fun TouchInjectionScope.dragRows(rows: Float, withSlop: Boolean = true) {
        val total = rows * rowHeight.toPx() + if (withSlop) viewConfiguration.touchSlop * (if (rows < 0) -1 else 1) else 0f
        val steps = 20
        repeat(steps) { moveBy(Offset(0f, total / steps)) }
    }

    @Test fun aDragReportsOneMoveOnRelease() = runComposeUiTest {
        showList()
        onNodeWithTag("handle-1").performTouchInput {
            down(center)
            dragRows(2.5f)
        }
        waitForIdle()
        assertEquals(listOf(2, 3, 1, 4), state.order)
        assertTrue(moves.isEmpty(), "saved before release: $moves")
        onNodeWithTag("handle-1").performTouchInput { up() }
        waitForIdle()
        assertEquals(listOf(ReorderMove(1, 0, 2)), moves)
        assertNull(state.order)
    }

    /** Review Focus 2: down and back to where it started saves nothing. */
    @Test fun aDragBackToItsPlaceReportsNothing() = runComposeUiTest {
        showList()
        onNodeWithTag("handle-2").performTouchInput {
            down(center)
            dragRows(2f)
            dragRows(-2f, withSlop = false)
            up()
        }
        waitForIdle()
        assertTrue(moves.isEmpty(), "moves $moves")
    }

    @Test fun aDragStaysInItsSection() = runComposeUiTest {
        showList()
        onNodeWithTag("handle-4").performTouchInput {
            down(center)
            dragRows(3f)
            up()
        }
        waitForIdle()
        onNodeWithTag("handle-1").performTouchInput {
            down(center)
            dragRows(-2f)
            up()
        }
        waitForIdle()
        assertTrue(moves.isEmpty(), "moves $moves")
    }

    @Test fun holdingNearTheBottomEdgeScrolls() = runComposeUiTest {
        showList(keys = (1..20).toList(), height = 200)
        onNodeWithTag("handle-1").performTouchInput {
            down(center)
            dragRows(2.6f)
        }
        // It scrolls until the list ends, then asks for no more frames.
        mainClock.advanceTimeBy(5_000)
        waitForIdle()
        assertTrue(list.firstVisibleItemIndex > 0, "the list did not scroll")
        onNodeWithTag("handle-1").performTouchInput { up() }
        waitForIdle()
        assertEquals(1, moves.size)
        assertTrue(moves.single().to > 3, "the row moved only to ${moves.single().to}")
    }
}
