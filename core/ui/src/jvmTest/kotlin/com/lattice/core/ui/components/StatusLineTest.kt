package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A status (#168): an icon per kind beside the words, and TalkBack reads only the words. */
@OptIn(ExperimentalTestApi::class)
class StatusLineTest {
    @Test fun eachKindShowsItsIconAndOnlyTheTextIsRead() {
        for (kind in StatusKind.entries) {
            runComposeUiTest {
                // As inside a clickable row: everything the line exposes merges into one item.
                setContent { LatticeTheme { Box(Modifier.semantics(mergeDescendants = true) {}) { StatusLine(kind, "Ready") } } }
                onNodeWithTag("status-icon-${kind.name.lowercase()}", useUnmergedTree = true).assertExists()
                val node = onNodeWithText("Ready")
                    .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                    .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ProgressBarRangeInfo))
                    .fetchSemanticsNode()
                assertEquals(listOf("Ready"), node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }, kind.name)
            }
        }
    }

    /** A line that wraps keeps its icon beside the first line, not halfway down the text. */
    @Test fun aWrappedLineKeepsItsIconOnTheFirstLine() = runComposeUiTest {
        setContent {
            LatticeTheme {
                Box(Modifier.width(160.dp)) {
                    StatusLine(StatusKind.Attention, "The file is not encrypted. Anyone who opens it can read your journal.")
                }
            }
        }
        val icon = onNodeWithTag("status-icon-attention", useUnmergedTree = true).getBoundsInRoot()
        val text = onNodeWithText("The file is not encrypted", substring = true).getBoundsInRoot()
        // Several lines tall, and the icon's middle within the first line (bodyMedium is 20 sp a line).
        assertTrue(text.bottom - text.top > 50.dp, "the text should wrap")
        assertTrue((icon.top + icon.bottom) / 2 - text.top < 20.dp, "icon middle ${(icon.top + icon.bottom) / 2 - text.top} below the text's top")
    }
}
