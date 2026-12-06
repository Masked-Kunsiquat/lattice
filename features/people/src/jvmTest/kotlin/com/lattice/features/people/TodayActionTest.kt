package com.lattice.features.people

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class TodayActionTest {
    @Test fun shownWithoutBadgeWhenNothingIsDue() = runComposeUiTest {
        var opened = 0
        setContent { LatticeTheme { TodayAction(0) { opened++ } } }
        onNodeWithTag("people-today").assertIsDisplayed().performClick()
        assertEquals(1, opened)
        onNodeWithText("0").assertDoesNotExist()
    }

    @Test fun showsCountWhenSomethingIsDue() = runComposeUiTest {
        setContent { LatticeTheme { TodayAction(3) {} } }
        onNodeWithText("3").assertIsDisplayed()
    }
}
