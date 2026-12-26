package com.lattice.core.data.insights

import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.datetime.LocalDate

/** One day's mood or energy. */
data class DayValue(val date: LocalDate, val value: Double)

/**
 * [welch] for days (#235). One day's mood carries over into the next, and so do many trackers (a sick
 * week, a visit), so days in a row are not separate evidence: taken as such, a tracker that has nothing to
 * do with mood held up in about 20% of simulated years instead of 5%.
 *
 * How much carries over is read from [with] and [without] themselves ([carryOver]). The variance of the
 * difference then follows from which days are on which side: days close together on the same side say
 * less, neighbors on opposite sides don't. It never comes out smaller than for independent days. After
 * Tang and Landes 2020 (PMC6999905), but by date, since a journal skips days.
 *
 * What is left: a mood that drifts over months can still make a tracker of the same months hold up.
 */
fun compareDays(with: List<DayValue>, without: List<DayValue>): Welch? {
    val a = Sample(with.map { it.value })
    val b = Sample(without.map { it.value })
    if (a.size < 2 || b.size < 2) return null
    val first = minOf(with.minOf { it.date }, without.minOf { it.date }).toEpochDays()
    val length = (maxOf(with.maxOf { it.date }, without.maxOf { it.date }).toEpochDays() - first + 1).toInt()
    // By day from the first; NaN where the journal has none.
    val residuals = DoubleArray(length) { Double.NaN }
    val weights = DoubleArray(length)
    for ((side, days, sign) in listOf(Triple(a, with, 1), Triple(b, without, -1))) {
        for (day in days) {
            val i = (day.date.toEpochDays() - first).toInt()
            residuals[i] = day.value - side.mean
            weights[i] = sign * sqrt(side.variance) / side.size
        }
    }
    return welch(a, b, inflation(weights, carryOver(residuals)))
}

/**
 * How alike two days in a row are, from 0 (not at all) to [MAX_CARRY_OVER], as the correlation r for which
 * pairs one to [MAX_GAP] days apart are as alike as r, r² and r³ say. More than one gap, so writing every
 * other day still shows it. [residuals] are the days less their side's mean, NaN for no day. A small
 * sample reads too low, by about (1 + 3r) / n (Kendall 1954), which is added back.
 */
internal fun carryOver(residuals: DoubleArray): Double {
    val n = residuals.count { !it.isNaN() }
    val variance = residuals.sumOf { if (it.isNaN()) 0.0 else it * it } / n
    if (n == 0 || variance == 0.0) return 0.0
    val pairs = IntArray(MAX_GAP + 1)
    var alike = 0.0
    for (gap in 1..MAX_GAP) {
        for (i in gap until residuals.size) {
            val product = residuals[i] * residuals[i - gap]
            if (product.isNaN()) continue
            pairs[gap]++
            alike += product / variance
        }
    }
    fun expected(r: Double) = (1..MAX_GAP).sumOf { pairs[it] * r.pow(it) }
    var low = 0.0
    var high = MAX_CARRY_OVER
    // `expected` only grows with r, so halving the range finds it.
    repeat(HALVINGS) {
        val middle = (low + high) / 2
        if (expected(middle) < alike) low = middle else high = middle
    }
    return (low + (1 + 3 * low) / n).coerceAtMost(MAX_CARRY_OVER)
}

/** How much larger the variance of the sum of [weights] times its days is when each day shares [r] with the next. */
private fun inflation(weights: DoubleArray, r: Double): Double {
    val independent = weights.sumOf { it * it }
    if (independent == 0.0) return 1.0
    var total = independent
    var gap = 1
    var share = r
    while (share >= NEGLIGIBLE && gap < weights.size) {
        for (i in gap until weights.size) total += 2 * share * weights[i] * weights[i - gap]
        gap++
        share *= r
    }
    return maxOf(1.0, total / independent)
}

private const val MAX_GAP = 3
private const val MAX_CARRY_OVER = 0.95
private const val HALVINGS = 30
private const val NEGLIGIBLE = 0.005
