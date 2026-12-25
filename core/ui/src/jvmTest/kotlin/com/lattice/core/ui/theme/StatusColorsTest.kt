package com.lattice.core.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

/** The status tones (#168) stay readable on the cards that show them and distinct from each other and from `error`. */
class StatusColorsTest {
    private fun linear(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    private fun contrast(a: Color, b: Color): Double {
        fun y(c: Color): Double = 0.2126 * linear(c.red) + 0.7152 * linear(c.green) + 0.0722 * linear(c.blue)
        val (hi, lo) = listOf(y(a), y(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    /** CIELAB (D65) of an sRGB colour. */
    private fun lab(c: Color): Triple<Double, Double, Double> {
        val r = linear(c.red)
        val g = linear(c.green)
        val b = linear(c.blue)
        val x = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047
        val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883
        fun f(t: Double) = if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116
        return Triple(116 * f(y) - 16, 500 * (f(x) - f(y)), 200 * (f(y) - f(z)))
    }

    /** CIE76 colour difference. */
    private fun deltaE(a: Color, b: Color): Double {
        val (l1, a1, b1) = lab(a)
        val (l2, a2, b2) = lab(b)
        return sqrt((l1 - l2).pow(2) + (a1 - a2).pow(2) + (b1 - b2).pow(2))
    }

    private val palettes = listOf(
        Triple("dark", darkStatusColors, listOf(latticeSurfaceDark, latticeSurfaceContainerLowDark) to latticeErrorDark),
        Triple("light", lightStatusColors, listOf(latticeSurfaceLight, latticeSurfaceContainerLowLight) to latticeErrorLight),
    )

    private fun StatusColors.tones() = listOf("good" to good, "working" to working, "attention" to attention)

    @Test fun statusTextIsReadableOnItsSurfaces() {
        for ((name, palette, rest) in palettes) {
            for ((tone, colour) in palette.tones()) {
                for (surface in rest.first) {
                    val ratio = contrast(colour, surface)
                    assertTrue(ratio >= 4.5, "$name $tone is only $ratio:1 on $surface")
                }
            }
        }
    }

    @Test fun theFourStatesStayDistinct() {
        for ((name, palette, rest) in palettes) {
            val all = palette.tones() + ("problem" to rest.second)
            for (i in all.indices) {
                for (j in i + 1 until all.size) {
                    val gap = deltaE(all[i].second, all[j].second)
                    assertTrue(gap >= 20.0, "$name: ${all[i].first} and ${all[j].first} are only $gap apart")
                }
            }
        }
    }

    @Test fun goodIsGreenWorkingIsBlueAttentionIsAmber() {
        for (palette in listOf(darkStatusColors, lightStatusColors)) {
            with(palette.good) { assertTrue(green > red && green > blue, "good $this") }
            with(palette.working) { assertTrue(blue > red && blue > green, "working $this") }
            with(palette.attention) { assertTrue(red > blue && green > blue, "attention $this") }
        }
    }
}
