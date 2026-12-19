package com.lattice.features.journal.timeline

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.core.ui.theme.LocalMoodColors
import kotlin.test.assertFalse
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** A strip day's face wears its mood colour (#129), the same colour as the rows' bars. */
@OptIn(ExperimentalTestApi::class)
class WeekStripTest {
    private val today = LocalDate(2026, 12, 16)
    private val day = LocalDate(2026, 12, 14)

    /** Renders the strip with [mark] on [day] and counts the pixels of each of [faces]' colours in that cell. */
    private fun ComposeUiTest.count(mark: DayMark, vararg faces: Face): List<Int> {
        var colours = emptyList<Color>()
        setContent {
            LatticeTheme {
                colours = faces.map { LocalMoodColors.current.of(it) }
                WeekStrip(today, firstDay = day, marks = mapOf(day to mark), onDay = {})
            }
        }
        val m = onNodeWithTag("strip-day-$day").captureToImage().toPixelMap()
        return colours.map { c ->
            var n = 0
            for (x in 0 until m.width) for (y in 0 until m.height) {
                val p = m[x, y]
                if (abs(p.red - c.red) < 0.02f && abs(p.green - c.green) < 0.02f && abs(p.blue - c.blue) < 0.02f) n++
            }
            n
        }
    }

    @Test fun aStripFaceWearsItsMoodColour() = runComposeUiTest {
        val n = count(DayMark.Mood(Face.AWFUL, listOf(Face.AWFUL)), Face.AWFUL).single()
        assertTrue(n > 20, "awful-coloured pixels: $n")
    }

    @Test fun aSwingShowsBothColours() = runComposeUiTest {
        val (awful, great) = count(DayMark.Mood(Face.MEH, listOf(Face.AWFUL, Face.GREAT)), Face.AWFUL, Face.GREAT)
        assertTrue(awful > 20, "awful-coloured pixels: $awful")
        assertTrue(great > 20, "great-coloured pixels: $great")
    }

    @Test fun twelveMoodsDrawWithoutGaps() = runComposeUiTest {
        val slices = List(12) { if (it % 2 == 0) Face.AWFUL else Face.GREAT }
        val (awful, great) = count(DayMark.Mood(Face.MEH, slices), Face.AWFUL, Face.GREAT)
        assertTrue(awful > 20, "awful-coloured pixels: $awful")
        assertTrue(great > 20, "great-coloured pixels: $great")
    }

    @Test fun aSwingReadsItsRange() = runComposeUiTest {
        count(DayMark.Mood(Face.MEH, listOf(Face.AWFUL, Face.GREAT)), Face.AWFUL)
        onNodeWithTag("strip-day-$day").assertContentDescriptionContains("from Awful to Great", substring = true)
    }

    @Test fun aSteadyDayReadsNoRange() = runComposeUiTest {
        count(DayMark.Mood(Face.GOOD, listOf(Face.GOOD, Face.GOOD)), Face.GOOD)
        val spoken = onNodeWithTag("strip-day-$day").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()
        assertFalse(" from " in spoken, spoken)
    }
}
