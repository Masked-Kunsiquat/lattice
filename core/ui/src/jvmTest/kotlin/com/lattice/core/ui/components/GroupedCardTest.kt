package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A card drawn as lazy items (#170): its top part carries the title and hint; the rows sit between. */
@OptIn(ExperimentalTestApi::class)
class GroupedCardTest {
    @Test fun theTitleIsAHeadingAndTheHintShows() = runComposeUiTest {
        setContent {
            LatticeTheme {
                Column {
                    CardTop("On person pages", "Drag to reorder.")
                    Text("Notes", Modifier.cardPart(CardEdge.Middle))
                    CardBottom()
                }
            }
        }
        onNodeWithText("On person pages").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        onNodeWithText("Drag to reorder.").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Heading))
        onNodeWithText("Notes").assertExists()
    }

    @Test fun aTopWithoutTitleShowsNoText() = runComposeUiTest {
        setContent { LatticeTheme { CardTop(null) } }
        assertEquals(0, onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().size)
    }
}
