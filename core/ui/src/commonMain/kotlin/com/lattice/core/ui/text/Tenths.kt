package com.lattice.core.ui.text

import kotlin.math.abs
import kotlin.math.floor

/** [x] in whole tenths, half away from zero. */
private fun tenths(x: Double): Long = floor(abs(x) * 10 + 0.5).toLong()

/**
 * [x] to one decimal place with its own sign: "+0.6", "−0.3" (U+2212), and "0.0" only for exactly 0.
 * A value that rounds to 0.0 keeps its sign, so a better row never shows a minus. Insights and the
 * person page's mood line share it.
 */
fun signedTenths(x: Double): String {
    val t = tenths(x)
    val sign = when {
        x > 0 -> "+"
        x < 0 -> "\u2212"
        else -> ""
    }
    return "$sign${t / 10}.${t % 10}"
}

/** A threshold to at most one decimal place: 7.0 is "7", 7.46 is "7.5". */
fun plainTenths(x: Double): String {
    val t = tenths(x)
    val sign = if (x < 0 && t > 0) "-" else ""
    return if (t % 10 == 0L) "$sign${t / 10}" else "$sign${t / 10}.${t % 10}"
}
