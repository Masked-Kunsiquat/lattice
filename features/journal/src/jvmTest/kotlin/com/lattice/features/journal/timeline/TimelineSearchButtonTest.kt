package com.lattice.features.journal.timeline

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class TimelineSearchButtonTest {
    @Test fun theSearchButtonOpensSearch() = runComposeUiTest {
        var opened = 0
        setContent {
            LatticeTheme {
                TimelineContent(
                    state = TimelineUiState(loaded = true),
                    today = LocalDate(2026, 12, 10),
                    onFace = {},
                    onWrite = {},
                    onOpen = {},
                    onSearch = { opened++ },
                    photo = { _, _, _ -> },
                )
            }
        }
        // Read once, as "Search": the emoji is not read as well.
        onNodeWithContentDescription("Search").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
        onNodeWithContentDescription("Search").performClick()
        assertEquals(1, opened)
    }
}
