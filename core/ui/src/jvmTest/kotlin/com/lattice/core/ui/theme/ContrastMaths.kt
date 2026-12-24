package com.lattice.core.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.cbrt
import kotlin.math.pow

/** CIELAB L* of an sRGB colour. */
internal fun lightness(c: Color): Double {
    val y = luminance(c)
    return if (y > 0.008856) 116 * cbrt(y) - 16 else 903.3 * y
}

private fun luminance(c: Color): Double {
    fun linear(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    return 0.2126 * linear(c.red) + 0.7152 * linear(c.green) + 0.0722 * linear(c.blue)
}

/** WCAG contrast ratio of two colours. */
internal fun contrast(a: Color, b: Color): Double {
    val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
    return (hi + 0.05) / (lo + 0.05)
}
