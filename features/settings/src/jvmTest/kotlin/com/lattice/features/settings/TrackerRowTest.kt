package com.lattice.features.settings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class TrackerRowTest {
    private val coffee = TrackerEntity(id = 2, tag = "coffee", label = "Coffee", emoji = "\u2615", kind = TrackerKind.COUNT, onBoard = true, boardOrder = 1)

    /** The move buttons are arrow icons read as "Move up" and "Move down" (#123); before, they were "↑" and "↓" with no label. */
    @Test fun theMoveButtonsAreLabelledIcons() = runComposeUiTest {
        var ups = 0
        setContent {
            LatticeTheme {
                TrackerRow(coffee, canMoveUp = true, canMoveDown = false, onUp = { ups++ }, onDown = {}, onEdit = {}, trailingLabel = "Archive", onTrailing = {})
            }
        }
        onNodeWithContentDescription("Move up").performClick()
        assertEquals(1, ups)
        onNodeWithContentDescription("Move down").assertIsNotEnabled()
        for (glyph in listOf("\u2191", "\u2193")) {
            assertEquals(0, onAllNodesWithText(glyph, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size, glyph)
        }
    }
}
