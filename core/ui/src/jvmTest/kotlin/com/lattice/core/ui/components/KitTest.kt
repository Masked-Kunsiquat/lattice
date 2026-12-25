package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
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

    /** A fold reads its state ("Collapsed", then "Expanded") with a chevron icon, not ▸ ▾ text (#123). */
    @Test fun aFoldButtonSaysWhetherItIsOpen() = runComposeUiTest {
        var open by mutableStateOf(false)
        setContent { FoldButton("Archived (2)", open = open, onToggle = { open = !open }) }
        onNodeWithText("Archived (2)").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).performClick()
        assertTrue(open)
        onNodeWithText("Archived (2)").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        assertEquals(0, onAllNodesWithText("\u25B8", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun backCanBeDisabled() = runComposeUiTest {
        setContent { SubPageScaffold(title = "Import", onBack = {}, backEnabled = false) { } }
        onNodeWithContentDescription("Back").assertIsNotEnabled()
    }

    /** The photo viewer's arrow stays white on black. */
    @Test fun backColorTintsTheArrow() = runComposeUiTest {
        setContent {
            SubPageScaffold(
                title = {
                },
                onBack = {
                },
                backTag = "the-back",
                containerColor = Color.Black,
                barColors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                ),
                backColor = Color.White,
            ) {
            }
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

    /** A stat tile is one item: read as "caption: value", one click (#129). */
    @Test fun aStatTileReadsAsOneItemAndClicks() = runComposeUiTest {
        var clicks = 0
        setContent { StatTile("Yesterday", "Last with", onClick = { clicks++ }) }
        onNodeWithContentDescription("Last with: Yesterday").assertHasClickAction().performClick()
        assertEquals(1, clicks)
    }

    @Test fun aSectionCardsAddIsALabelledIcon() = runComposeUiTest {
        var adds = 0
        setContent { SectionCard("About", onAdd = { adds++ }, addDescription = "Add to About") { Text("body") } }
        onNode(hasText("About") and isHeading()).assertExists()
        onNodeWithText("body").assertExists()
        onNodeWithContentDescription("Add to About").performClick()
        assertEquals(1, adds)
    }

    @Test fun aFoldedSectionOpensOnATap() = runComposeUiTest {
        setContent { FoldedSection("Given · 2") { Text("Board game") } }
        onNodeWithText("Board game").assertDoesNotExist()
        onNodeWithText("Given · 2").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).performClick()
        onNodeWithText("Board game").assertExists()
        onNodeWithText("Given · 2").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    }

    /** A long value ("12 months ago") wraps in a narrow tile instead of being cut off (#129 review). */
    @Test fun aLongTileValueWrapsInsteadOfClipping() = runComposeUiTest {
        setContent {
            Row {
                Box(Modifier.width(100.dp)) { StatTile("Today", "Last with", {}, Modifier.testTag("short")) }
                Box(Modifier.width(100.dp)) { StatTile("12 months ago", "Last with", {}, Modifier.testTag("long")) }
            }
        }
        val short = onNodeWithTag("short").getBoundsInRoot().let { it.bottom - it.top }
        val long = onNodeWithTag("long").getBoundsInRoot().let { it.bottom - it.top }
        assertTrue(long > short, "long $long, short $short")
    }

    @Test fun aClickableSectionCardClicks() = runComposeUiTest {
        var clicks = 0
        setContent { SectionCard(null, Modifier.testTag("card"), onClick = { clicks++ }) { Text("Stay in touch") } }
        onNodeWithTag("card").assertHasClickAction().performClick()
        assertEquals(1, clicks)
    }

    /** The face is decorative: the name beside it says who it is. */
    @Test fun theFaceIsDecorative() = runComposeUiTest {
        setContent { InitialsFace("Sam Lee", seed = 1) }
        // The merged tree is what accessibility services read; the unmerged test tree keeps every node.
        onNodeWithText("SL").assertDoesNotExist()
    }

    @Test fun emptyStateShowsText() = runComposeUiTest {
        setContent { EmptyState("Nothing here yet.") }
        onNodeWithText("Nothing here yet.").assertExists()
    }
}
