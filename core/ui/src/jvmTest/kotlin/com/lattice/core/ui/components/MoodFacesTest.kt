package com.lattice.core.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.mood.Face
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
        for (x in 0 until m.width) for (y in 0 until m.height) {
            val p = m[x, y]
            if (abs(p.red - c.red) < 0.02f && abs(p.green - c.green) < 0.02f && abs(p.blue - c.blue) < 0.02f) n++
        }
        return n
    }

    @Test fun coloredFacesWearTheirMoodColour() = runComposeUiTest {
        var awful = Color.Unspecified
        setContent { LatticeTheme { awful = LocalMoodColors.current.of(Face.AWFUL); MoodFaces(selected = null, onSelect = {}, colored = true) } }
        assertTrue(onNodeWithContentDescription("Awful").captureToImage().pixelsOf(awful) > 20)
    }

    @Test fun plainFacesStayPlain() = runComposeUiTest {
        var awful = Color.Unspecified
        setContent { LatticeTheme { awful = LocalMoodColors.current.of(Face.AWFUL); MoodFaces(selected = null, onSelect = {}) } }
        assertEquals(0, onNodeWithContentDescription("Awful").captureToImage().pixelsOf(awful))
    }
}
