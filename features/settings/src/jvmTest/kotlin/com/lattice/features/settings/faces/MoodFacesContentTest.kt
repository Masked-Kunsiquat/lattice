package com.lattice.features.settings.faces

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

@OptIn(ExperimentalTestApi::class)
class MoodFacesContentTest {
    private class Recorder : MoodFacesActions {
        val chosen = mutableListOf<MoodFaceStyle>()
        override fun choose(style: MoodFaceStyle) {
            chosen += style
        }
    }

    private fun tag(style: MoodFaceStyle) = "mood-faces-${style.name.lowercase()}"

    @Test fun eachRowShowsItsOwnStyle() = runComposeUiTest {
        setContent { LatticeTheme(darkTheme = true, dynamicColor = false) { MoodFacesContent(MoodFacesUiState(MoodFaceStyle.SHAPES), Recorder(), {}) } }
        // Emoji is left out of the pixel check: a headless test has no emoji font to compare.
        val images = MoodFaceStyle.entries.filter { it != MoodFaceStyle.EMOJI }.associateWith { onNodeWithTag(tag(it)).captureToImage().toPixelMap() }
        val keys = images.keys.toList()
        for (a in keys) {
            for (b in keys) {
                if (a < b) {
                    // Same size, same name column: only the drawn faces make two rows differ (the names differ too, so compare the faces' half).
                    val ia = images.getValue(a)
                    val ib = images.getValue(b)
                    var differing = 0
                    for (x in ia.width / 2 until ia.width) for (y in 0 until ia.height) if (ia[x, y] != ib[x, y]) differing++
                    assertNotEquals(0, differing, "$a and $b draw the same faces")
                }
            }
        }
    }

    @Test fun aRowReadsAsItsNameAndState() = runComposeUiTest {
        setContent { LatticeTheme { MoodFacesContent(MoodFacesUiState(MoodFaceStyle.LINE), Recorder(), {}) } }
        onNodeWithTag(tag(MoodFaceStyle.LINE)).assertIsSelected()
        onNodeWithTag(tag(MoodFaceStyle.SHAPES)).assertIsNotSelected()
        for (style in MoodFaceStyle.entries) {
            val text = onNodeWithTag(tag(style)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.map { it.text }
            // Only the name: the five faces, the emoji ones included, add nothing to what is read.
            assertEquals(listOf(style.name.lowercase().replaceFirstChar(Char::uppercase)), text)
        }
    }

    @Test fun aTapChoosesThatStyle() = runComposeUiTest {
        val actions = Recorder()
        var state by mutableStateOf(MoodFacesUiState(MoodFaceStyle.SHAPES))
        setContent { LatticeTheme { MoodFacesContent(state, actions, {}) } }
        onNodeWithTag(tag(MoodFaceStyle.ROUND)).performClick()
        assertEquals(listOf(MoodFaceStyle.ROUND), actions.chosen)
        state = MoodFacesUiState(MoodFaceStyle.ROUND)
        onNodeWithTag(tag(MoodFaceStyle.ROUND)).assertIsSelected()
    }

    @Test fun nothingIsChosenBeforeTheStyleIsRead() = runComposeUiTest {
        val actions = Recorder()
        setContent { LatticeTheme { MoodFacesContent(MoodFacesUiState(selected = null), actions, {}) } }
        for (style in MoodFaceStyle.entries) onNodeWithTag(tag(style)).assertIsNotSelected()
        onNodeWithTag(tag(MoodFaceStyle.LINE)).performClick()
        assertEquals(emptyList(), actions.chosen)
    }
}
