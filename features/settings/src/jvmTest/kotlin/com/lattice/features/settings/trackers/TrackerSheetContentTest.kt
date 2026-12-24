package com.lattice.features.settings.trackers

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.settings.TrackerDraft
import com.lattice.features.settings.TrackerError
import kotlin.test.Test
import kotlin.test.assertEquals

/** The tracker editor sheet (#169): invented trackers only. */
@OptIn(ExperimentalTestApi::class)
class TrackerSheetContentTest {
    private val coffee = TrackerEntity(id = 2, tag = "coffee", label = "Coffee", emoji = "☕", kind = TrackerKind.COUNT, unit = "cups", onBoard = true, boardOrder = 1)

    private class Calls {
        val list = mutableListOf<String>()
        var draft: TrackerDraft? = null
    }

    private fun androidx.compose.ui.test.ComposeUiTest.sheet(initial: TrackerEntity?, error: TrackerError? = null, calls: Calls = Calls()): Calls {
        setContent {
            LatticeTheme {
                TrackerSheetContent(
                    initial = initial, error = error, onChange = { calls.list += "change" },
                    onSave = { calls.draft = it; calls.list += "save" },
                    onArchive = { calls.list += "archive" }, onRestore = { calls.list += "restore" }, onCancel = { calls.list += "cancel" },
                )
            }
        }
        return calls
    }

    @Test fun theTagIsEditableOnlyWhenAdding() = runComposeUiTest {
        var adding by androidx.compose.runtime.mutableStateOf(true)
        setContent {
            LatticeTheme {
                TrackerSheetContent(initial = if (adding) null else coffee, error = null, onChange = {}, onSave = {}, onArchive = {}, onRestore = {}, onCancel = {})
            }
        }
        onNodeWithText("Add tracker").assertExists()
        onNodeWithTag("tracker-tag").assertIsEnabled()
        onNodeWithText("What you type in an entry: #tag. It can't change later.").assertExists()
        onNodeWithTag("tracker-tag").performTextInput("sauna")
        onNodeWithText("What you type in an entry: #sauna. It can't change later.").assertExists()
        adding = false
        waitForIdle()
        onNodeWithText("Edit tracker").assertExists()
        onNodeWithTag("tracker-tag").assertIsNotEnabled()
        onNodeWithText("Can't change: your entries use #coffee.").assertExists()
    }

    @Test fun eachKindExplainsItself() = runComposeUiTest {
        sheet(null)
        onNodeWithText("Did it or not, once a day.").assertExists()
        onNodeWithText("Count").performClick()
        onNodeWithText("How many times: each tap adds one.").assertExists()
        onNodeWithText("Did it or not, once a day.").assertDoesNotExist()
        onNodeWithText("Value").performClick()
        onNodeWithText("A number you type, like hours of sleep.").assertExists()
    }

    @Test fun theUnitHidesForToggleAndClears() = runComposeUiTest {
        val calls = sheet(null)
        onNodeWithTag("tracker-unit").assertDoesNotExist()
        onNodeWithText("Count").performClick()
        onNodeWithTag("tracker-unit").performTextInput("cups")
        onNodeWithText("Toggle").performClick()
        onNodeWithTag("tracker-unit").assertDoesNotExist()
        onNodeWithText("Count").performClick()
        onNodeWithTag("tracker-unit").assert(!hasText("cups", substring = true))
        onNodeWithTag("tracker-tag").performTextInput("tea")
        onNodeWithTag("tracker-name").performTextInput("Tea")
        onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(null, calls.draft?.unit?.ifBlank { null })
    }

    @Test fun thePreviewFollowsTheKind() = runComposeUiTest {
        sheet(null)
        onNodeWithTag("tracker-name").performTextInput("Sleep")
        onNodeWithTag("tracker-preview").performScrollTo().assertTextContains("⭐ Sleep").assertTextContains("Added today")
        onNodeWithText("Count").performClick()
        onNodeWithTag("tracker-preview").assertTextContains("2 today")
        onNodeWithText("Value").performClick()
        onNodeWithTag("tracker-unit").performTextInput("h")
        onNodeWithTag("tracker-preview").assertTextContains("⭐ 7.5 h").assertTextContains("Today")
    }

    @Test fun aBlankNamePreviewsAsName() = runComposeUiTest {
        sheet(null)
        onNodeWithTag("tracker-preview").performScrollTo().assertTextContains("⭐ Name")
    }

    @Test fun cancelWhenAdding() = runComposeUiTest {
        val calls = sheet(null)
        onNodeWithText("Archive").assertDoesNotExist()
        onNodeWithText("Restore").assertDoesNotExist()
        onNodeWithText("Cancel").performScrollTo().performClick()
        assertEquals(listOf("cancel"), calls.list)
    }

    @Test fun archiveWhenEditing() = runComposeUiTest {
        val calls = sheet(coffee)
        onNodeWithText("Cancel").assertDoesNotExist()
        onNodeWithText("Restore").assertDoesNotExist()
        onNodeWithText("Archive").performScrollTo().performClick()
        assertEquals(listOf("archive"), calls.list)
    }

    @Test fun restoreWhenArchived() = runComposeUiTest {
        val calls = sheet(coffee.copy(archived = true))
        onNodeWithText("Cancel").assertDoesNotExist()
        onNodeWithText("Archive").assertDoesNotExist()
        onNodeWithText("Restore").performScrollTo().performClick()
        assertEquals(listOf("restore"), calls.list)
    }

    @Test fun saveSendsTheDraft() = runComposeUiTest {
        val calls = sheet(coffee)
        onNodeWithTag("tracker-name").performTextReplacement("Espresso")
        onNodeWithTag("on-board-switch").performScrollTo().performClick()
        onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(TrackerDraft("coffee", "Espresso", "☕", TrackerKind.COUNT, "cups", onBoard = false), calls.draft)
    }

    @Test fun errorsShowBesideTheirFields() = runComposeUiTest {
        var error by androidx.compose.runtime.mutableStateOf<TrackerError?>(TrackerError.TagTaken)
        setContent {
            LatticeTheme { TrackerSheetContent(initial = null, error = error, onChange = {}, onSave = {}, onArchive = {}, onRestore = {}, onCancel = {}) }
        }
        onNodeWithTag("tracker-tag").assertTextContains("That tag is already used by another tracker.")
        error = TrackerError.BlankLabel
        waitForIdle()
        onNodeWithTag("tracker-name").assertTextContains("Enter a name.")
        error = TrackerError.Other
        waitForIdle()
        onNodeWithText("Could not save. Try again.").assertExists()
    }

    @Test fun theSheetOpensWithItsForm() = runComposeUiTest {
        setContent {
            LatticeTheme { TrackerSheet(initial = coffee, error = null, onChange = {}, onSave = {}, onArchive = {}, onRestore = {}, onDismiss = {}) }
        }
        waitForIdle()
        onNodeWithText("Edit tracker").assertExists()
        onNodeWithTag("tracker-name").assertTextContains("Coffee")
    }
}
