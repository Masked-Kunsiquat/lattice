package com.lattice.features.journal.entry

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/** The editor's frame: its back guard, its Close, and check-in mode (#165). */
@OptIn(ExperimentalTestApi::class)
class EntryEditorContentTest {
    private var closed = 0
    private var deleted = 0

    private val at = Instant.parse("2026-12-04T09:05:00Z")
    private val clean = EntryEditorUiState(
        loaded = true,
        isNew = false,
        text = "A walk",
        occurredAt = at,
        baseline = EditorBaseline("A walk", null, at),
    )

    private fun androidx.compose.ui.test.ComposeUiTest.show(initial: EntryEditorUiState): (EntryEditorUiState) -> Unit {
        var state by mutableStateOf(initial)
        setContent {
            LatticeTheme {
                EntryEditorContent(
                    state = state,
                    onClose = { closed++ },
                    onText = { t -> state = state.copy(text = t) },
                    onMood = {},
                    onClearMood = {},
                    onOccurredAt = {},
                    onAddPhotos = null,
                    onRemovePhoto = {},
                    onSave = {},
                    onDelete = { deleted++ },
                    onAddPerson = { _, _ -> },
                    onSkipPerson = {},
                    onDismissPending = {},
                )
            }
        }
        return { state = it }
    }

    @Test fun closeWithoutChangesLeaves() = runComposeUiTest {
        show(clean)
        onNodeWithTag("editor-close").performClick()
        waitForIdle()
        assertEquals(1, closed)
        onNodeWithText("Discard changes?").assertDoesNotExist()
    }

    @Test fun closeWithChangesAsksFirst() = runComposeUiTest {
        show(clean.copy(text = "A longer walk"))
        onNodeWithTag("editor-close").performClick()
        waitForIdle()
        onNodeWithText("Discard changes?").assertExists()
        assertEquals(0, closed)
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(1, closed)
    }

    @Test fun checkInModeIsUnchanged() = runComposeUiTest {
        show(clean.copy(isCheckIn = true))
        onNodeWithText("Edit check-in").assertExists()
        onNodeWithText("Note").assertExists()
        onNodeWithTag("editor-close").assertDoesNotExist()
    }
}
