package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertTrue

/** A status in a bordered card (#171): the photo-recovery card and the notifications-off banner. */
@OptIn(ExperimentalTestApi::class)
class StatusCardTest {
    @Test fun showsItsLineAndAction() = runComposeUiTest {
        setContent {
            LatticeTheme {
                StatusCard(StatusKind.Attention, "Some photos are still being restored.") {
                    TextButton(onClick = {}) { Text("Open settings") }
                }
            }
        }
        onNodeWithText("Some photos are still being restored.").assertExists()
        onNodeWithTag("status-icon-attention", useUnmergedTree = true).assertExists()
        onNodeWithText("Open settings").assertExists()
    }

    @Test fun theActionKeepsItsWidthWithLargeText() = runComposeUiTest {
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                LatticeTheme {
                    Box(Modifier.width(360.dp)) {
                        StatusCard(StatusKind.Attention, "Notifications are off for Lattice, so no reminder can reach you today") {
                            TextButton(onClick = {}, modifier = Modifier.testTag("action")) { Text("Open settings") }
                        }
                    }
                }
            }
        }
        val action = onNodeWithTag("action").getBoundsInRoot()
        val root = onRoot().getBoundsInRoot()
        assertTrue(action.right - action.left > 40.dp, "action width ${action.right - action.left}")
        assertTrue(action.right <= root.right, "action ends at ${action.right}, root at ${root.right}")
    }
}
