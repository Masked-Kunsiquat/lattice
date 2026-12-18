package com.lattice.core.ui.text

import kotlin.math.abs
import kotlin.math.floor

/** [x] in whole tenths, half away from zero. */
private fun tenths(x: Double): Long = units(x, 1)

/** |[x]| in units of 10^-[places], half away from zero. */
private fun units(x: Double, places: Int): Long = floor(abs(x) * scale(places) + 0.5).toLong()

private fun scale(places: Int): Double {
    var s = 1.0
    repeat(places) { s *= 10 }
    return s
}

/**
 * An [estimate] and the rest of its figures (its range, [others]) with one shared number of decimal
 * places, which only the estimate decides: one, or two when one would show a nonzero estimate as zero,
 * so a small difference that holds up reads "+0.04 (likely +0.01 to +0.07)" and never "+0.0" (#126,
 * the owner's ruling: an ordinary row whose range end rounds to zero stays at one place). Each figure
 * keeps its own sign (U+2212 for a minus) even when it rounds to zero, so a better row never shows a
 * minus; exactly 0 is "0.0". Insights and the person page's mood line share it.
 */
fun signedFigures(estimate: Double, vararg others: Double): List<String> {
    val places = if (estimate != 0.0 && units(estimate, 1) == 0L) 2 else 1
    val divisor = scale(places).toLong()
    return (listOf(estimate) + others.toList()).map { x ->
        val u = units(x, places)
        val sign = when {
            x > 0 -> "+"
            x < 0 -> "\u2212"
            else -> ""
        }
        "$sign${u / divisor}.${(u % divisor).toString().padStart(places, '0')}"
    }
}

/** A threshold to at most one decimal place: 7.0 is "7", 7.46 is "7.5". */
fun plainTenths(x: Double): String {
    val t = tenths(x)
    val sign = if (x < 0 && t > 0) "-" else ""
    return if (t % 10 == 0L) "$sign${t / 10}" else "$sign${t / 10}.${t % 10}"
}
