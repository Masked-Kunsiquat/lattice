package com.lattice.core.ui.components

import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class KitTest {
    @Test fun subPageShowsTitleBackAndContent() = runComposeUiTest {
        var backs = 0
        setContent { SubPageScaffold(title = "Labels", onBack = { backs++ }, backTag = "the-back") { Text("body") } }
        onNodeWithText("Labels").assertExists()
        onNodeWithText("body").assertExists()
        onNodeWithTag("the-back").performClick()
        assertEquals(1, backs)
    }

    @Test fun theTitleCanBeAnyComposable() = runComposeUiTest {
        setContent { SubPageScaffold(title = { Text("a search box") }, onBack = {}) { } }
        onNodeWithText("a search box").assertExists()
        onNodeWithContentDescription("Back").assertExists()
        onNodeWithText("Back").assertDoesNotExist() // an arrow now (#123), read aloud as "Back"
    }

    @Test fun backCanBeDisabled() = runComposeUiTest {
        setContent { SubPageScaffold(title = "Import", onBack = {}, backEnabled = false) { } }
        onNodeWithContentDescription("Back").assertIsNotEnabled()
    }

    /** The photo viewer's arrow stays white on black. */
    @Test fun backColorTintsTheArrow() = runComposeUiTest {
        setContent {
            SubPageScaffold(title = {}, onBack = {}, backTag = "the-back", containerColor = Color.Black, barColors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black), backColor = Color.White) { }
        }
        val m = onNodeWithTag("the-back").captureToImage().toPixelMap()
        assertTrue((0 until m.width * m.height).any { m[it % m.width, it / m.width] == Color.White })
    }

    @Test fun confirmDialogButtons() = runComposeUiTest {
        var confirmed = 0
        var dismissed = 0
        setContent { ConfirmDialog("Delete this entry?", "This can't be undone.", "Delete", onConfirm = { confirmed++ }, onDismiss = { dismissed++ }) }
        onNodeWithText("This can't be undone.").assertExists()
        onNodeWithTag("confirm-delete").performClick()
        onNodeWithText("Cancel").performClick()
        assertEquals(1, confirmed)
        assertEquals(1, dismissed)
    }

    @Test fun emptyStateShowsText() = runComposeUiTest {
        setContent { EmptyState("Nothing here yet.") }
        onNodeWithText("Nothing here yet.").assertExists()
    }
}
