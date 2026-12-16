package com.lattice.core.data.insights

import kotlin.math.abs
import kotlin.math.sqrt

/** A difference in means ([estimate] = with − without) with its 95% range and two-sided p. */
data class Welch(val estimate: Double, val low: Double, val high: Double, val p: Double)

/**
 * Welch's two-sample comparison of [with] against [without]: their difference in means, its 95%
 * interval and the two-sided p. Null when either side has fewer than 2 values or the standard error
 * is 0 (every day the same, up to rounding noise), so such a row is never claimed.
 */
fun welch(with: List<Double>, without: List<Double>): Welch? {
    if (with.size < 2 || without.size < 2) return null
    val (meanA, varA) = meanAndVariance(with)
    val (meanB, varB) = meanAndVariance(without)
    val a = varA / with.size
    val b = varB / without.size
    val se = sqrt(a + b)
    // Below 1e-9 is rounding noise, not variation: day means such as 0.3 do not sum exactly, so a constant
    // side's variance comes out near 1e-33. Moods keep 2 decimals, so real variation is many orders above this.
    if (se.isNaN() || se < MIN_STANDARD_ERROR) return null
    val df = (a + b) * (a + b) / (a * a / (with.size - 1) + b * b / (without.size - 1))
    val estimate = meanA - meanB
    val half = StudentT.quantile(0.975, df) * se
    val p = 2 * (1 - StudentT.cdf(abs(estimate) / se, df))
    return Welch(estimate, estimate - half, estimate + half, p.coerceIn(0.0, 1.0))
}

private const val MIN_STANDARD_ERROR = 1e-9

/** The mean and the sample variance (n − 1). */
private fun meanAndVariance(values: List<Double>): Pair<Double, Double> {
    val mean = values.average()
    return mean to values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)
}

/**
 * Benjamini–Hochberg at [q]: which of [p] pass, in input order. The largest rank k with
 * p(k) ≤ k·q/m passes along with every smaller p.
 */
fun benjaminiHochberg(p: List<Double>, q: Double = 0.05): List<Boolean> {
    val m = p.size
    val order = p.indices.sortedBy { p[it] }
    var cut = -1
    order.forEachIndexed { rank, i -> if (p[i] <= (rank + 1) * q / m) cut = rank }
    val pass = BooleanArray(m)
    for (rank in 0..cut) pass[order[rank]] = true
    return pass.toList()
}
