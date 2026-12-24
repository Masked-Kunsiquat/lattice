package com.lattice.core.ui.components

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A status (#168): an icon per kind beside the words, and TalkBack reads only the words. */
@OptIn(ExperimentalTestApi::class)
class StatusLineTest {
    @Test fun eachKindShowsItsIconAndOnlyTheTextIsRead() {
        for (kind in StatusKind.entries) {
            runComposeUiTest {
                setContent { LatticeTheme { StatusLine(kind, "Ready") } }
                onNodeWithTag("status-icon-${kind.name.lowercase()}", useUnmergedTree = true).assertExists()
                val node = onNodeWithText("Ready")
                    .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                    .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ProgressBarRangeInfo))
                    .fetchSemanticsNode()
                assertEquals(listOf("Ready"), node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }, kind.name)
            }
        }
    }
}
