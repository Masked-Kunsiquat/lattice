package com.lattice.features.journal.timeline

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.core.ui.theme.LocalMoodColors
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** A strip day's face wears its mood colour (#129), the same colour as the rows' bars. */
@OptIn(ExperimentalTestApi::class)
class WeekStripTest {
    @Test fun aStripFaceWearsItsMoodColour() = runComposeUiTest {
        val today = LocalDate(2026, 12, 16)
        val day = LocalDate(2026, 12, 14)
        var awful = Color.Unspecified
        setContent {
            LatticeTheme {
                awful = LocalMoodColors.current.of(Face.AWFUL)
                WeekStrip(today, firstDay = day, marks = mapOf(day to DayMark.Mood(Face.AWFUL)), onDay = {})
            }
        }
        val m = onNodeWithTag("strip-day-$day").captureToImage().toPixelMap()
        var n = 0
        for (x in 0 until m.width) for (y in 0 until m.height) {
            val p = m[x, y]
            if (abs(p.red - awful.red) < 0.02f && abs(p.green - awful.green) < 0.02f && abs(p.blue - awful.blue) < 0.02f) n++
        }
        assertTrue(n > 20, "awful-coloured pixels: $n")
    }
}
