package com.lattice.features.people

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
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// The stored order puts a hidden category between shown ones.
private val NOTES = DetailCategory(1, "Notes", "notes", 0, false)
private val PETS = DetailCategory(5, "Pets", null, 1, true)
private val LIKES = DetailCategory(2, "Likes", "likes", 2, false)
private val HOBBIES = DetailCategory(4, "Hobbies", null, 3, false)
private val ALL = listOf(NOTES, PETS, LIKES, HOBBIES)

private class RecordingCategories(
    private val counts: Map<Long, Int> = emptyMap(),
    private val failingCounts: Set<Long> = emptySet(),
    /** When set, saves park their `onDone` here instead of finishing at once. */
    private val parkSaves: Boolean = false,
) : CategoriesActions {
    val calls = mutableListOf<String>()
    val parked = mutableListOf<() -> Unit>()
    private fun finish(onDone: () -> Unit) {
        if (parkSaves) parked += onDone else onDone()
    }
    override fun add(name: String, onDone: () -> Unit) {
        calls += "add($name)"
        finish(onDone)
    }
    override fun rename(id: Long, name: String, onDone: () -> Unit) {
        calls += "rename($id,$name)"
        finish(onDone)
    }
    override fun setHidden(id: Long, hidden: Boolean) {
        calls += "setHidden($id,$hidden)"
    }

    /** Each move's failure callback, for a test to fail it. */
    val moveFailures = mutableListOf<() -> Unit>()
    override fun move(id: Long, toIndex: Int, onFailed: () -> Unit) {
        calls += "move($id,$toIndex)"
        moveFailures += onFailed
    }
    override fun delete(id: Long) {
        calls += "delete($id)"
    }
    override suspend fun detailCount(id: Long): DataResult<Int> =
        if (id in failingCounts) DataResult.Error(IllegalStateException("boom")) else DataResult.Success(counts[id] ?: 0)
}

/** The categories tab (#170): two cards, ⊖/⊕, drag with one save, TalkBack moves, Delete in the dialog. */
@OptIn(ExperimentalTestApi::class)
class CategoriesContentTest {
    private fun ComposeUiTest.show(
        actions: CategoriesActions,
        categories: List<DetailCategory> = ALL,
        message: () -> UiText? = { null },
    ) {
        setContent { OrganizeHost(PeopleOrganizeTab.CATEGORIES, categories = categories, categoryActions = actions, categoryMessage = message()) }
    }

    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    /** Drags [id]'s handle by [rows] of its own row's height, past the touch slop, in small steps, and lets go. */
    private fun ComposeUiTest.dragHandle(id: Long, rows: Float) {
        val height = onNodeWithTag("category-$id").fetchSemanticsNode().boundsInRoot.height
        onNodeWithTag("category-handle-$id", useUnmergedTree = true).performTouchInput {
            val total = rows * height + viewConfiguration.touchSlop * (if (rows < 0) -1 else 1)
            down(center)
            repeat(20) { moveBy(Offset(0f, total / 20)) }
            up()
        }
        waitForIdle()
    }

    private fun ComposeUiTest.talkBackMoves(id: Long): List<String> =
        onNodeWithTag("category-$id").fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

    /** #119 minor: a refusal reaches the open dialog as its sentence. */
    @Test fun aMessageShowsInTheAddDialog() = runComposeUiTest {
        show(RecordingCategories(), message = { InputProblem.CATEGORY_TAKEN.text() })
        onNodeWithText("Add category").performClick()
        waitForIdle()
        onNodeWithText("There is already a category with that name.").assertExists()
    }

    @Test fun theTwoCardsHoldShownAndHidden() = runComposeUiTest {
        show(RecordingCategories())
        onNodeWithText("On person pages").assertExists()
        onNodeWithText("Drag to reorder.").assertExists()
        onNodeWithText("Hidden").assertExists()
        onNodeWithText("Hidden categories keep their details but don't show on person pages.").assertExists()
        onNodeWithTag("category-hide-5").assertContentDescriptionEquals("Show Pets on person pages")
        onNodeWithTag("category-hide-4").assertContentDescriptionEquals("Hide Hobbies")
        assertTrue(top("category-5") > top("category-4"), "Pets is not in the card below")
        onNodeWithTag("category-handle-5", useUnmergedTree = true).assertDoesNotExist()
        assertEquals(2, onAllNodesWithText("Built-in", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun noHiddenCardWhenNoneAreHidden() = runComposeUiTest {
        show(RecordingCategories(), categories = listOf(NOTES, LIKES, HOBBIES))
        onNodeWithText("Hidden").assertDoesNotExist()
        onNodeWithText("None shown.").assertDoesNotExist()
    }

    @Test fun noneShownWhenAllAreHidden() = runComposeUiTest {
        show(RecordingCategories(), categories = ALL.map { it.copy(hidden = true) })
        onNodeWithText("None shown.").assertExists()
        onNodeWithText("Hidden").assertExists()
    }

    @Test fun hideAndShowCallSetHidden() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        onNodeWithTag("category-hide-5").performClick()
        onNodeWithTag("category-hide-4").performClick()
        waitForIdle()
        assertEquals(listOf("setHidden(5,false)", "setHidden(4,true)"), actions.calls)
    }

    /** Review Focus 1: Pets (hidden) sits between Notes and Likes; Hobbies up past Likes lands right before Likes. */
    @Test fun dragAcrossAHiddenCategorySavesTheFullIndex() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        dragHandle(4, -1.5f)
        assertEquals(listOf("move(4,2)"), actions.calls)
        // The dropped order shows while the save runs.
        assertTrue(top("category-4") < top("category-2"), "Hobbies did not stay above Likes")
    }

    @Test fun moveUpAndDownForTalkBack() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        assertEquals(listOf("Move down"), talkBackMoves(1))
        assertEquals(listOf("Move up", "Move down"), talkBackMoves(2))
        assertEquals(listOf("Move up"), talkBackMoves(4))
        assertEquals(emptyList(), talkBackMoves(5))
        runOnIdle {
            onNodeWithTag("category-4").fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Move up" }.action()
        }
        waitForIdle()
        assertEquals(listOf("move(4,2)"), actions.calls)
    }

    /** Review Focus 4: when the move's save fails, the stored order shows again. */
    @Test fun aFailedMoveShowsTheStoredOrderAgain() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        dragHandle(4, -1.5f)
        assertTrue(top("category-4") < top("category-2"))
        actions.moveFailures.last()()
        waitForIdle()
        assertTrue(top("category-4") > top("category-2"), "the unsaved order stayed")
    }

    /** CodeRabbit on #182: a second failure, whatever its message, restores the stored order too. */
    @Test fun aSecondFailedMoveShowsTheStoredOrderAgain() = runComposeUiTest {
        val actions = RecordingCategories()
        var message by mutableStateOf<UiText?>(null)
        show(actions, message = { message })
        repeat(2) { attempt ->
            dragHandle(4, -1.5f)
            assertTrue(top("category-4") < top("category-2"), "attempt $attempt did not move")
            message = UiText.Raw("Could not save.")
            actions.moveFailures.last()()
            waitForIdle()
            assertTrue(top("category-4") > top("category-2"), "attempt $attempt left the unsaved order")
        }
        assertEquals(2, actions.calls.count { it.startsWith("move") })
    }

    /** CodeRabbit on #182: until a move settles, another is not sent (it would be checked against the old order). */
    @Test fun aMoveWhileTheLastIsSavingIsNotSent() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        dragHandle(4, -1.5f)
        runOnIdle {
            // To a third order (the top), not back to the stored one, which the old code dropped anyway.
            onNodeWithTag("category-4").fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Move up" }.action()
        }
        waitForIdle()
        assertEquals(1, actions.calls.count { it.startsWith("move") }, actions.calls.toString())
    }

    /** CodeRabbit on #182: when the list changes mid-drag, the drag is dropped instead of saved against the new list. */
    @Test fun aListChangeDuringADragDropsTheDrag() = runComposeUiTest {
        val actions = RecordingCategories()
        var categories by mutableStateOf(ALL)
        setContent { OrganizeHost(PeopleOrganizeTab.CATEGORIES, categories = categories, categoryActions = actions) }
        val height = onNodeWithTag("category-4").fetchSemanticsNode().boundsInRoot.height
        val handle = onNodeWithTag("category-handle-4", useUnmergedTree = true)
        handle.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, -(height + viewConfiguration.touchSlop) / 10)) }
        }
        waitForIdle()
        categories = ALL.map { if (it.id == 1L) it.copy(hidden = true) else it }
        waitForIdle()
        handle.performTouchInput {
            repeat(10) { moveBy(Offset(0f, -height / 10)) }
            up()
        }
        waitForIdle()
        assertEquals(emptyList(), actions.calls.filter { it.startsWith("move") })
    }

    /** Review Focus 5: large text on a narrow phone keeps ⊖ and ≡ on the row. */
    @Test fun rowsKeepTheirControlsWithLargeText() = runComposeUiTest {
        val long = DetailCategory(7, "Things they always bring up", "notes", 0, false)
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                Box(Modifier.width(360.dp)) {
                    OrganizeHost(PeopleOrganizeTab.CATEGORIES, categories = listOf(long, HOBBIES))
                }
            }
        }
        val row = onNodeWithTag("category-7").fetchSemanticsNode().boundsInRoot
        for (tag in listOf("category-hide-7", "category-handle-7")) {
            val b = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(b.width > 0f && b.left >= row.left && b.right <= row.right, "$tag is squeezed: $b in $row")
        }
    }

    @Test fun categoriesBuiltInHasNoDelete() = runComposeUiTest {
        show(RecordingCategories())
        for (id in listOf(1L, 2L)) {
            onNodeWithTag("category-$id").performClick()
            onNodeWithText("Built-in: it can be renamed or hidden, not deleted.").assertExists()
            onNodeWithTag("category-delete-$id").assertDoesNotExist()
            onNodeWithText("Cancel").performClick()
            waitForIdle()
        }
        for (id in listOf(4L, 5L)) {
            onNodeWithTag("category-$id").performClick()
            onNodeWithTag("category-delete-$id").assertExists()
            onNodeWithText("Built-in: it can be renamed or hidden, not deleted.").assertDoesNotExist()
            onNodeWithText("Cancel").performClick()
            waitForIdle()
        }
    }

    @Test fun deletingCategoryWithDetailsConfirmsWithCount() = runComposeUiTest {
        val actions = RecordingCategories(counts = mapOf(4L to 2))
        show(actions)
        onNodeWithTag("category-4").performClick()
        onNodeWithTag("category-delete-4").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Delete \"Hobbies\" and its 2 details?")).fetchSemanticsNodes().size == 1 }
        onNodeWithTag("name-field").assertDoesNotExist()
        onNodeWithTag("confirm-cancel").performClick()
        waitForIdle()
        onNodeWithTag("name-field").assertDoesNotExist()
        assertTrue(actions.calls.isEmpty(), "calls ${actions.calls}")

        onNodeWithTag("category-4").performClick()
        onNodeWithTag("category-delete-4").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Delete \"Hobbies\" and its 2 details?")).fetchSemanticsNodes().size == 1 }
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(listOf("delete(4)"), actions.calls)
    }

    @Test fun deletingEmptyCategoryStillAsks() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        onNodeWithTag("category-5").performClick()
        onNodeWithTag("category-delete-5").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Delete \"Pets\"?")).fetchSemanticsNodes().size == 1 }
        onNodeWithText("No one has details in it.").assertExists()
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(listOf("delete(5)"), actions.calls)
    }

    @Test fun failedCountDoesNotOpenDeleteConfirmation() = runComposeUiTest {
        val actions = RecordingCategories(counts = mapOf(4L to 2), failingCounts = setOf(4L))
        show(actions)
        onNodeWithTag("category-4").performClick()
        onNodeWithTag("category-delete-4").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Nothing was deleted", substring = true)).fetchSemanticsNodes().size == 1 }
        onNodeWithTag("name-field").assertDoesNotExist()
        onNodeWithTag("confirm-delete").assertDoesNotExist()
        assertEquals(0, onAllNodes(hasText("No one has details in it.")).fetchSemanticsNodes().size)
        assertTrue(actions.calls.isEmpty(), "calls ${actions.calls}")
    }

    @Test fun lateSaveDoesNotCloseANewerDialog() = runComposeUiTest {
        val actions = RecordingCategories(parkSaves = true)
        show(actions)
        onNodeWithTag("categories-add").performClick()
        onNodeWithTag("name-field").performTextReplacement("Food")
        onNodeWithTag("name-save").performClick()
        waitForIdle()
        assertEquals(1, actions.parked.size)
        // Cancel while the save is running, then open Rename and type a draft.
        onNodeWithText("Cancel").performClick()
        onNodeWithTag("category-4").performClick()
        onNodeWithTag("name-field").performTextReplacement("Interests")
        // The first save finishes now: Rename must stay open with its draft.
        actions.parked.single()()
        waitForIdle()
        onNodeWithTag("name-field").assertTextContains("Interests")
    }

    @Test fun renameAndAdd() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        onNodeWithTag("category-4").performClick()
        onNodeWithTag("name-field").assertTextContains("Hobbies").performTextReplacement("Interests")
        onNodeWithTag("name-save").performClick()
        onNodeWithTag("categories-add").performClick()
        onNodeWithTag("name-field").performTextReplacement("Food")
        onNodeWithTag("name-save").performClick()
        waitForIdle()
        assertEquals(listOf("rename(4,Interests)", "add(Food)"), actions.calls)
    }
}
