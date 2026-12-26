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
    val residuals = (with.map { it.copy(value = it.value - a.mean) } + without.map { it.copy(value = it.value - b.mean) })
    val weights = with.map { it.copy(value = sqrt(a.variance) / a.size) } + without.map { it.copy(value = -sqrt(b.variance) / b.size) }
    return welch(a, b, inflation(weights, carryOver(residuals)))
}

/**
 * Calls [block] with every two of these days that are 1 to [maxGap] days apart. It looks only at days that
 * are there, never at the calendar between them: an imported entry may carry any date at all.
 */
private inline fun List<DayValue>.pairs(maxGap: Int, block: (gap: Int, product: Double) -> Unit) {
    val sorted = sortedBy { it.date }
    val days = sorted.map { it.date.toEpochDays().toLong() }
    for (i in sorted.indices) {
        var k = i + 1
        while (k < sorted.size && days[k] - days[i] <= maxGap) {
            block((days[k] - days[i]).toInt(), sorted[i].value * sorted[k].value)
            k++
        }
    }
}

/**
 * How alike two days in a row are, from 0 (not at all) to [MAX_CARRY_OVER], as the correlation r for which
 * pairs one to [MAX_GAP] days apart are as alike as r, r² and r³ say. More than one gap, so writing every
 * other day still shows it. [residuals] are the days less their side's mean. A small sample
 * reads too low, by about (1 + 3r) / n (Kendall 1954), which is added back.
 */
internal fun carryOver(residuals: List<DayValue>): Double {
    val n = residuals.size
    val variance = residuals.sumOf { it.value * it.value } / n
    if (n == 0 || variance == 0.0) return 0.0
    val pairs = IntArray(MAX_GAP + 1)
    var alike = 0.0
    residuals.pairs(MAX_GAP) { gap, product ->
        pairs[gap]++
        alike += product / variance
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
private fun inflation(weights: List<DayValue>, r: Double): Double {
    val independent = weights.sumOf { it.value * it.value }
    if (independent == 0.0 || r == 0.0) return 1.0
    // As far apart as two days still share anything worth counting.
    val reach = generateSequence(r) { it * r }.takeWhile { it >= NEGLIGIBLE }.toList()
    var total = independent
    weights.pairs(reach.size) { gap, product -> total += 2 * reach[gap - 1] * product }
    return maxOf(1.0, total / independent)
}

private const val MAX_GAP = 3
private const val MAX_CARRY_OVER = 0.95
private const val HALVINGS = 30
private const val NEGLIGIBLE = 0.005
