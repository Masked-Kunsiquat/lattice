package com.lattice.core.ui.components

import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Close-and-trailing row the check-in and the editor share (#165). */
@OptIn(ExperimentalTestApi::class)
class FormHeaderTest {
    @Test fun closeCallsOnCloseAndTrailingShows() = runComposeUiTest {
        var closed = 0
        setContent {
            LatticeTheme {
                FormHeader(closeText = "Close", onClose = { closed++ }) { Text("22:10") }
            }
        }
        onNodeWithText("22:10").assertExists()
        onNodeWithText("Close").performClick()
        assertEquals(1, closed)
    }
}
