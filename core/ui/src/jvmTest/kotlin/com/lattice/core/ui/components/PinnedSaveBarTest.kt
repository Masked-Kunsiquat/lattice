package com.lattice.core.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The error line over a pinned Save that the check-in and the editor share (#165). */
@OptIn(ExperimentalTestApi::class)
class PinnedSaveBarTest {
    @Test fun errorShowsAboveSaveAndDisabledSaveDoesNothing() = runComposeUiTest {
        var saved = 0
        var enabled by mutableStateOf(false)
        setContent {
            LatticeTheme {
                PinnedSaveBar(saveText = "Save", enabled = enabled, onSave = { saved++ }, error = "Couldn't save")
            }
        }
        onNodeWithText("Couldn't save").assertExists()
        assertTrue(
            onNodeWithText("Couldn't save").getBoundsInRoot().top < onNodeWithText("Save").getBoundsInRoot().top,
        )
        onNodeWithText("Save").assertIsNotEnabled()
        onNodeWithText("Save").performClick()
        assertEquals(0, saved)

        enabled = true
        waitForIdle()
        onNodeWithText("Save").assertIsEnabled()
        onNodeWithText("Save").performClick()
        assertEquals(1, saved)
    }
}
