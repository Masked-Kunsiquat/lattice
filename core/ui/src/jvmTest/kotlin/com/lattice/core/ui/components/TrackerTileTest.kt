package com.lattice.core.ui.components

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class TrackerTileTest {
    @Test fun selectedTileAnnouncesItsStateAndClick() = runComposeUiTest {
        var clicks = 0
        setContent {
            LatticeTheme {
                TrackerTile(emoji = "☕", label = "Coffee", detail = "2 today", selected = true, onClick = { clicks++ })
            }
        }
        onNodeWithText("☕ Coffee").assertTextContains("2 today").assertHasClickAction()
        onNodeWithText("☕ Coffee").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).performClick()
        assertEquals(1, clicks)
    }

    @Test fun optionalLongClickResetsAValueTile() = runComposeUiTest {
        var reset = 0
        setContent { LatticeTheme { TrackerTile(emoji = "😴", label = "7 h", selected = true, onClick = {}, onLongClick = { reset++ }) } }
        onNodeWithText("😴 7 h").performTouchInput { longClick() }
        assertEquals(1, reset)
    }

    /** The board's preview (#169): a tile with no click is not a button. */
    @Test fun aTileWithoutClickIsNotAButton() = runComposeUiTest {
        setContent { LatticeTheme { TrackerTile(emoji = "☕", label = "Coffee", detail = "2 today", selected = true, onClick = null) } }
        onNodeWithText("☕ Coffee").assertTextContains("2 today").assertHasNoClickAction()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Role))
    }
}
