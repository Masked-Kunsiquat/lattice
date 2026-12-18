package com.lattice.features.people

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val NOTES = DetailCategory(1, "Notes", "notes", 0, false)
private val LIKES = DetailCategory(2, "Likes", "likes", 1, false)
private val HOBBIES = DetailCategory(4, "Hobbies", null, 2, false)
private val PETS = DetailCategory(5, "Pets", null, 3, true)

private class RecordingCategories(
    private val counts: Map<Long, Int> = emptyMap(),
    private val failingCounts: Set<Long> = emptySet(),
    /** When set, saves park their `onDone` here instead of finishing at once. */
    private val parkSaves: Boolean = false,
) : CategoriesActions {
    val calls = mutableListOf<String>()
    val parked = mutableListOf<() -> Unit>()
    private fun finish(onDone: () -> Unit) { if (parkSaves) parked += onDone else onDone() }
    override fun add(name: String, onDone: () -> Unit) { calls += "add($name)"; finish(onDone) }
    override fun rename(id: Long, name: String, onDone: () -> Unit) { calls += "rename($id,$name)"; finish(onDone) }
    override fun setHidden(id: Long, hidden: Boolean) { calls += "setHidden($id,$hidden)" }
    override fun move(id: Long, toIndex: Int) { calls += "move($id,$toIndex)" }
    override fun delete(id: Long) { calls += "delete($id)" }
    override suspend fun detailCount(id: Long): DataResult<Int> =
        if (id in failingCounts) DataResult.Error(IllegalStateException("boom")) else DataResult.Success(counts[id] ?: 0)
}

@OptIn(ExperimentalTestApi::class)
class CategoriesContentTest {
    private fun ComposeUiTest.show(
        actions: CategoriesActions,
        categories: List<DetailCategory> = listOf(NOTES, LIKES, HOBBIES, PETS),
        message: UiText? = null,
    ) {
        setContent {
            LatticeTheme {
                CategoriesContent(categories = categories, actions = actions, message = message, onMessageShown = {}, onBack = {})
            }
        }
    }

    /** #119 minor: a refusal reaches the open dialog as its sentence. */
    @Test fun aMessageShowsInTheAddDialog() = runComposeUiTest {
        show(RecordingCategories(), message = InputProblem.CATEGORY_TAKEN.text())
        onNodeWithText("Add category").performClick()
        waitForIdle()
        onNodeWithText("There is already a category with that name.").assertExists()
    }

    /** The reorder buttons are arrow icons read as "Move up" and "Move down" (#123), not "↑ Up" text. */
    @Test fun theMoveButtonsAreLabelledIcons() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        onNodeWithTag("category-down-${NOTES.id}").assertContentDescriptionEquals("Move down").performClick()
        onNodeWithTag("category-up-${LIKES.id}").assertContentDescriptionEquals("Move up")
        assertEquals(0, onAllNodesWithText("\u2191", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("\u2193", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun categoriesBuiltInHasNoDelete() = runComposeUiTest {
        show(RecordingCategories())
        onNodeWithTag("category-delete-1").assertDoesNotExist()
        onNodeWithTag("category-delete-2").assertDoesNotExist()
        onNodeWithTag("category-delete-4").assertExists()
        onNodeWithTag("category-delete-5").assertExists()
        // Built-ins can still be hidden and renamed.
        onNodeWithTag("category-hide-1").assertExists()
        onNodeWithTag("category-rename-1").assertExists()
    }

    @Test fun deletingCategoryWithDetailsConfirmsWithCount() = runComposeUiTest {
        val actions = RecordingCategories(counts = mapOf(4L to 2))
        show(actions)
        onNodeWithTag("category-delete-4").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Delete \"Hobbies\" and its 2 details?")).fetchSemanticsNodes().size == 1 }
        onNodeWithTag("confirm-cancel").performClick()
        waitForIdle()
        assertTrue(actions.calls.isEmpty(), "calls ${actions.calls}")

        onNodeWithTag("category-delete-4").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Delete \"Hobbies\" and its 2 details?")).fetchSemanticsNodes().size == 1 }
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(listOf("delete(4)"), actions.calls)
    }

    @Test fun deletingEmptyCategoryStillAsks() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        onNodeWithTag("category-delete-5").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Delete \"Pets\"?")).fetchSemanticsNodes().size == 1 }
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(listOf("delete(5)"), actions.calls)
    }

    @Test fun failedCountDoesNotOpenDeleteConfirmation() = runComposeUiTest {
        val actions = RecordingCategories(counts = mapOf(4L to 2), failingCounts = setOf(4L))
        show(actions)
        onNodeWithTag("category-delete-4").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Nothing was deleted", substring = true)).fetchSemanticsNodes().size == 1 }
        onNodeWithTag("confirm-delete").assertDoesNotExist()
        onAllNodes(hasText("No one has details in it.")).assertCountEquals(0)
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
        onNodeWithTag("category-rename-4").performClick()
        onNodeWithTag("name-field").performTextReplacement("Interests")
        // The first save finishes now: Rename must stay open with its draft.
        actions.parked.single()()
        waitForIdle()
        onNodeWithTag("name-field").assertTextContains("Interests")
    }

    @Test fun hideMoveRenameAdd() = runComposeUiTest {
        val actions = RecordingCategories()
        show(actions)
        onNodeWithText("Pets (hidden)").assertExists()
        onNodeWithTag("category-hide-5").assertTextContains("Show").performClick()
        onNodeWithTag("category-hide-4").assertTextContains("Hide").performClick()
        // The first cannot go up and the last cannot go down.
        onNodeWithTag("category-up-1").assertDoesNotExist()
        onNodeWithTag("category-down-5").assertDoesNotExist()
        onNodeWithTag("category-up-4").performClick()
        onNodeWithTag("category-down-4").performClick()
        onNodeWithTag("category-rename-4").performClick()
        onNodeWithTag("name-field").assertTextContains("Hobbies").performTextReplacement("Interests")
        onNodeWithTag("name-save").performClick()
        onNodeWithTag("categories-add").performClick()
        onNodeWithTag("name-field").performTextReplacement("Food")
        onNodeWithTag("name-save").performClick()
        waitForIdle()
        assertEquals(
            listOf("setHidden(5,false)", "setHidden(4,true)", "move(4,1)", "move(4,3)", "rename(4,Interests)", "add(Food)"),
            actions.calls,
        )
    }
}
