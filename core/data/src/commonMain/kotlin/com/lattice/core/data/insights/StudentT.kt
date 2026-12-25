package com.lattice.core.data.insights

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

/** Student's t distribution for a real-valued [df] > 0 (Welch's df is fractional). No dependency: written here. */
object StudentT {
    /** P(T ≤ [t]) with [df] degrees of freedom. */
    fun cdf(t: Double, df: Double): Double {
        require(df > 0) { "df must be positive" }
        if (t == 0.0) return 0.5
        val tail = 0.5 * regularizedBeta(df / (df + t * t), df / 2, 0.5)
        return if (t > 0) 1 - tail else tail
    }

    /** The t with [cdf] = [p], for 0 < [p] < 1, to about 1e-12. */
    fun quantile(p: Double, df: Double): Double {
        require(p > 0 && p < 1) { "p must be in (0, 1)" }
        if (p == 0.5) return 0.0
        if (p < 0.5) return -quantile(1 - p, df)
        var low = 0.0
        var high = 1.0
        while (cdf(high, df) < p) {
            low = high
            high *= 2
        }
        repeat(200) {
            val mid = (low + high) / 2
            if (cdf(mid, df) < p) low = mid else high = mid
            if (high - low <= 1e-13 * high) return (low + high) / 2
        }
        return (low + high) / 2
    }

    /** I_x(a, b), the regularized incomplete beta function, by its continued fraction. */
    private fun regularizedBeta(x: Double, a: Double, b: Double): Double {
        if (x <= 0) return 0.0
        if (x >= 1) return 1.0
        val front = exp(lnGamma(a + b) - lnGamma(a) - lnGamma(b) + a * ln(x) + b * ln(1 - x))
        // The fraction converges fast for x < (a + 1) / (a + b + 2); use the symmetry otherwise.
        return if (x < (a + 1) / (a + b + 2)) {
            front * betaFraction(x, a, b) / a
        } else {
            1 - front * betaFraction(1 - x, b, a) / b
        }
    }

    /** Lentz's method for the incomplete beta continued fraction. */
    private fun betaFraction(x: Double, a: Double, b: Double): Double {
        val tiny = 1e-300
        var c = 1.0
        var d = 1 - (a + b) * x / (a + 1)
        if (abs(d) < tiny) d = tiny
        d = 1 / d
        var h = d
        for (m in 1..10_000) {
            val m2 = 2 * m
            var aa = m * (b - m) * x / ((a + m2 - 1) * (a + m2))
            d = 1 + aa * d
            if (abs(d) < tiny) d = tiny
            c = 1 + aa / c
            if (abs(c) < tiny) c = tiny
            d = 1 / d
            h *= d * c
            aa = -(a + m) * (a + b + m) * x / ((a + m2) * (a + m2 + 1))
            d = 1 + aa * d
            if (abs(d) < tiny) d = tiny
            c = 1 + aa / c
            if (abs(c) < tiny) c = tiny
            d = 1 / d
            val step = d * c
            h *= step
            if (abs(step - 1) < 1e-15) break
        }
        return h
    }

    /** ln Γ(z) for z > 0: Lanczos (g = 7, 9 terms), with the reflection formula below 0.5. */
    private fun lnGamma(z: Double): Double {
        if (z < 0.5) return ln(PI / abs(sin(PI * z))) - lnGamma(1 - z)
        val x = z - 1
        var sum = LANCZOS[0]
        for (i in 1 until LANCZOS.size) sum += LANCZOS[i] / (x + i)
        val t = x + 7.5
        return 0.5 * ln(2 * PI) + (x + 0.5) * ln(t) - t + ln(sum)
    }

    private val LANCZOS = doubleArrayOf(
        0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
        -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6,
        1.5056327351493116e-7,
    )
}
