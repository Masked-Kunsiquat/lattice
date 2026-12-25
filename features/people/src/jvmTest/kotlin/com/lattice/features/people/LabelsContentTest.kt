package com.lattice.features.people

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.RelationshipLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class RecordingLabels : LabelsActions {
    val calls = mutableListOf<String>()
    var parkSaves = false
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
    override fun delete(id: Long) {
        calls += "delete($id)"
    }
}

/** The labels tab (#170): one card, a tap to rename, Delete in the dialog for your own. */
@OptIn(ExperimentalTestApi::class)
class LabelsContentTest {
    private val labels = listOf(
        RelationshipLabel(1, "Family", "family", 0),
        RelationshipLabel(2, "Friend", "friend", 1),
        RelationshipLabel(3, "Work", "work", 2),
        RelationshipLabel(4, "Neighbour", null, 3),
    )

    private fun ComposeUiTest.show(actions: LabelsActions) {
        setContent { OrganizeHost(PeopleOrganizeTab.LABELS, labels = labels, labelActions = actions) }
    }

    @Test fun builtInLabelsExplainThemselves() = runComposeUiTest {
        show(RecordingLabels())
        assertEquals(3, onAllNodesWithText("Built-in", useUnmergedTree = true).fetchSemanticsNodes().size)
        for (id in 1L..3L) {
            onNodeWithTag("label-$id").performClick()
            onNodeWithText("Built-in: it can be renamed, not deleted.").assertExists()
            onNodeWithTag("label-delete-$id").assertDoesNotExist()
            onNodeWithText("Cancel").performClick()
            waitForIdle()
        }
        onNodeWithTag("label-4").performClick()
        onNodeWithTag("label-delete-4").assertExists()
        onNodeWithText("Built-in: it can be renamed, not deleted.").assertDoesNotExist()
    }

    @Test fun deleteLabelAsksFirst() = runComposeUiTest {
        val actions = RecordingLabels()
        show(actions)
        onNodeWithTag("label-4").performClick()
        onNodeWithTag("label-delete-4").performClick()
        waitForIdle()
        // The edit dialog closed first; the confirmation stands alone.
        onNodeWithTag("name-field").assertDoesNotExist()
        onNodeWithText("Delete \"Neighbour\"?").assertExists()
        onNodeWithText("It is removed from everyone who has it. Their pages and entries stay.").assertExists()
        onNodeWithTag("confirm-cancel").performClick()
        waitForIdle()
        // Cancel goes back to the list, not to the edit dialog.
        onNodeWithTag("name-field").assertDoesNotExist()
        onNodeWithTag("confirm-delete").assertDoesNotExist()
        assertTrue(actions.calls.isEmpty())
        onNodeWithTag("label-4").performClick()
        onNodeWithTag("label-delete-4").performClick()
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(listOf("delete(4)"), actions.calls)
    }

    @Test fun lateSaveDoesNotCloseANewerDialog() = runComposeUiTest {
        val actions = RecordingLabels().also { it.parkSaves = true }
        show(actions)
        onNodeWithTag("labels-add").performClick()
        onNodeWithTag("name-field").performTextReplacement("Cousin")
        onNodeWithTag("name-save").performClick()
        waitForIdle()
        assertEquals(1, actions.parked.size)
        onNodeWithText("Cancel").performClick()
        onNodeWithTag("label-1").performClick()
        onNodeWithTag("name-field").performTextReplacement("Kin")
        actions.parked.single()()
        waitForIdle()
        onNodeWithTag("name-field").assertTextContains("Kin")
    }

    @Test fun addAndRename() = runComposeUiTest {
        val actions = RecordingLabels()
        show(actions)
        onNodeWithTag("label-1").performClick()
        onNodeWithTag("name-field").assertTextContains("Family").performTextReplacement("Kin")
        onNodeWithTag("name-save").performClick()
        onNodeWithTag("labels-add").performClick()
        onNodeWithTag("name-field").performTextReplacement("Club")
        onNodeWithTag("name-save").performClick()
        waitForIdle()
        assertEquals(listOf("rename(1,Kin)", "add(Club)"), actions.calls)
    }
}
