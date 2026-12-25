package com.lattice.features.journal.entry

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The unknown-handles sheet: it cannot be hidden while a person is being added, and it scrolls (#129). */
@OptIn(ExperimentalTestApi::class)
class UnknownHandlesSheetTest {
    @Test fun itStaysWhileAPersonIsBeingAdded() = runComposeUiTest {
        var dismissed = 0
        setContent {
            LatticeTheme {
                UnknownHandlesSheet(
                    handles = listOf("jo"),
                    adding = setOf("jo"),
                    errors = emptyMap(),
                    onAdd = { _, _ -> },
                    onSkip = {},
                    onDismiss = { dismissed++ },
                )
            }
        }
        waitForIdle()
        onNodeWithText("Add people?").assertExists()
        onNode(hasContentDescription("Close sheet", substring = true, ignoreCase = true)).performClick()
        waitForIdle()
        assertEquals(0, dismissed)
        onNodeWithText("Add people?").assertExists()
    }

    @Test fun manyHandlesScroll() = runComposeUiTest {
        setContent {
            LatticeTheme {
                UnknownHandlesSheet(
                    handles = (1..12).map { "person$it" },
                    adding = emptySet(),
                    errors = emptyMap(),
                    onAdd = { _, _ -> },
                    onSkip = {},
                    onDismiss = {},
                )
            }
        }
        waitForIdle()
        onNode(hasScrollAction()).assertExists()
    }
}
