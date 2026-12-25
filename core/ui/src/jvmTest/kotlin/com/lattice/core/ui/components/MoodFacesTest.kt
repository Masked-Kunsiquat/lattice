package com.lattice.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.core.ui.theme.LocalMoodColors
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The timeline's faces wear their mood colours (#129), so the row bars' colours can be learned. */
@OptIn(ExperimentalTestApi::class)
class MoodFacesTest {
    private fun ImageBitmap.pixelsOf(c: Color): Int {
        val m = toPixelMap()
        var n = 0
        for (x in 0 until m.width) {
            for (y in 0 until m.height) {
                val p = m[x, y]
                if (abs(p.red - c.red) < 0.02f && abs(p.green - c.green) < 0.02f && abs(p.blue - c.blue) < 0.02f) n++
            }
        }
        return n
    }

    @Test fun emojiKeepsItsDiscAndColouredRing() = runComposeUiTest {
        var awful = Color.Unspecified
        setContent {
            LatticeTheme(moodFaces = MoodFaceStyle.EMOJI) {
                awful = LocalMoodColors.current.of(Face.AWFUL)
                MoodFaces(selected = null, onSelect = {}, colored = true)
            }
        }
        assertTrue(onNodeWithContentDescription("Awful").captureToImage().pixelsOf(awful) > 20)
    }

    @Test fun plainFacesStayPlain() = runComposeUiTest {
        var awful = Color.Unspecified
        setContent {
            LatticeTheme(moodFaces = MoodFaceStyle.EMOJI) {
                awful = LocalMoodColors.current.of(Face.AWFUL)
                MoodFaces(selected = null, onSelect = {})
            }
        }
        assertEquals(0, onNodeWithContentDescription("Awful").captureToImage().pixelsOf(awful))
    }

    /** A drawn face already wears its colour: no grey disc behind it and no mood ring round it (#132). */
    @Test fun aDrawnStyleHasNoDiscOrColouredRing() = runComposeUiTest {
        var background = Color.Unspecified
        setContent {
            LatticeTheme(darkTheme = true, dynamicColor = false, moodFaces = MoodFaceStyle.SHAPES) {
                background = MaterialTheme.colorScheme.background
                Box(Modifier.background(MaterialTheme.colorScheme.background)) { MoodFaces(selected = null, onSelect = {}, colored = true) }
            }
        }
        // The face is 44 dp in a 56 dp target: the 6 dp margin holds neither the disc nor the ring.
        val m = onNodeWithContentDescription("Awful").captureToImage().toPixelMap()
        for (x in 0..3) {
            assertTrue(
                abs(m[x, 28].red - background.red) < 0.02f && abs(m[x, 28].green - background.green) < 0.02f,
                "pixel $x is not the background",
            )
        }
    }

    @Test fun aSelectedDrawnFaceKeepsItsHighlightAndRing() = runComposeUiTest {
        var primary = Color.Unspecified
        setContent {
            LatticeTheme(darkTheme = true, dynamicColor = false, moodFaces = MoodFaceStyle.SHAPES) {
                primary = MaterialTheme.colorScheme.primary
                MoodFaces(selected = Face.GOOD, onSelect = {})
            }
        }
        assertTrue(onNodeWithContentDescription("Good").captureToImage().pixelsOf(primary) > 20)
    }

    /** At font scale 2 on a 360 dp phone all five faces fit the row, in every style (#132). */
    @Test fun allFiveFitAt360dpWithLargeText() {
        for (style in MoodFaceStyle.entries) {
            runComposeUiTest {
                setContent {
                    val d = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale = 2f)) {
                        LatticeTheme(darkTheme = true, dynamicColor = false, moodFaces = style) {
                            Box(Modifier.width(360.dp)) { MoodFaces(selected = Face.MEH, onSelect = {}) }
                        }
                    }
                }
                val bounds = Face.entries.map { onNodeWithContentDescription(it.name.lowercase().replaceFirstChar(Char::uppercase)).getBoundsInRoot() }
                for (b in bounds) assertTrue(b.left >= 0.dp && b.right <= 360.dp, "$style: a face leaves the row ($b)")
                for (i in 0 until bounds.size - 1) assertTrue(bounds[i].right <= bounds[i + 1].left, "$style: faces $i and ${i + 1} overlap")
            }
        }
    }

    /** Changing the style only redraws: the selected face stays selected (#132). */
    @Test fun changingTheStyleKeepsTheSelection() = runComposeUiTest {
        var style by mutableStateOf(MoodFaceStyle.SHAPES)
        setContent { LatticeTheme(moodFaces = style) { MoodFaces(selected = Face.GOOD, onSelect = {}) } }
        for (next in MoodFaceStyle.entries) {
            style = next
            waitForIdle()
            onNodeWithContentDescription("Good").assertIsSelected()
        }
    }
}
