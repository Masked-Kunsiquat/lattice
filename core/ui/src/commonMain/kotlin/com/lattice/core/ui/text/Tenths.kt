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

/** The most decimal places [signedFigures] grows to. */
private const val MAX_FIGURE_PLACES = 3

/**
 * An estimate and its range ([values]) with one shared number of decimal places: one, or more (at most
 * three) while a nonzero value would show as zero, so a small difference that holds up reads "+0.04"
 * and never "+0.0" (#126). Each keeps its own sign (U+2212 for a minus) even when it rounds to zero,
 * so a better row never shows a minus; exactly 0 is "0.0". Insights and the person page's mood line
 * share it.
 */
fun signedFigures(vararg values: Double): List<String> {
    var places = 1
    while (places < MAX_FIGURE_PLACES && values.any { it != 0.0 && units(it, places) == 0L }) places++
    return values.map { x ->
        val u = units(x, places)
        val sign = when {
            x > 0 -> "+"
            x < 0 -> "\u2212"
            else -> ""
        }
        val whole = u / scale(places).toLong()
        val fraction = (u % scale(places).toLong()).toString().padStart(places, '0')
        "$sign$whole.$fraction"
    }
}

/** A threshold to at most one decimal place: 7.0 is "7", 7.46 is "7.5". */
fun plainTenths(x: Double): String {
    val t = tenths(x)
    val sign = if (x < 0 && t > 0) "-" else ""
    return if (t % 10 == 0L) "$sign${t / 10}" else "$sign${t / 10}.${t % 10}"
}
