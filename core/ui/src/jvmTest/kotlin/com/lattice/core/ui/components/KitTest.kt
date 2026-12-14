package com.lattice.core.ui.components

import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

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
        onNodeWithText("Back").assertExists()
    }

    @Test fun backCanBeDisabled() = runComposeUiTest {
        setContent { SubPageScaffold(title = "Import", onBack = {}, backEnabled = false) { } }
        onNodeWithText("Back").assertIsNotEnabled()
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
