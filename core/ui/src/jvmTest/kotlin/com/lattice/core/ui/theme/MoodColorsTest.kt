package com.lattice.core.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

class MoodColorsTest {
    /** CIELAB L* of an sRGB colour. */
    private fun lightness(c: Color): Double {
        fun linear(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        val y = 0.2126 * linear(c.red) + 0.7152 * linear(c.green) + 0.0722 * linear(c.blue)
        return if (y > 0.008856) 116 * cbrt(y) - 16 else 903.3 * y
    }

    @Test fun everyMoodColourDiffersInLightness() {
        for ((name, palette) in listOf("dark" to darkMoodColors, "light" to lightMoodColors)) {
            val all = with(palette) { listOf("awful" to awful, "bad" to bad, "meh" to meh, "good" to good, "great" to great, "none" to none) }
            for (i in all.indices) for (j in i + 1 until all.size) {
                val gap = kotlin.math.abs(lightness(all[i].second) - lightness(all[j].second))
                assertTrue(gap >= 8.0, "$name: ${all[i].first} and ${all[j].first} are only $gap L* apart")
            }
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        fun y(c: Color): Double {
            fun linear(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
            return 0.2126 * linear(c.red) + 0.7152 * linear(c.green) + 0.0722 * linear(c.blue)
        }
        val (hi, lo) = listOf(y(a), y(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    /** Lines and bars (the trend, the range bars) stand out from the screen: at least 3:1 (WCAG non-text). */
    @Test fun marksStandOutOnTheirBackground() {
        for ((palette, background) in listOf(darkMoodColors to latticeBackgroundDark, lightMoodColors to latticeBackgroundLight)) {
            assertTrue(contrast(palette.goodInk, background) >= 3.0, "good ink ${contrast(palette.goodInk, background)}")
            assertTrue(contrast(palette.bad, background) >= 3.0, "bad ${contrast(palette.bad, background)}")
        }
    }

    @Test fun goodIsBlueAndBadIsOrange() {
        for (palette in listOf(darkMoodColors, lightMoodColors)) {
            assertTrue(palette.good.blue > palette.good.red)
            assertTrue(palette.great.blue > palette.great.red)
            assertTrue(palette.bad.red > palette.bad.blue)
            assertTrue(palette.awful.red > palette.awful.blue)
        }
    }
}
