package com.lattice.core.data.insights

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StatsTest {
    @Test fun welchOnKnownSamples() {
        val w = welch(listOf(1.0, 2.0, 3.0, 4.0, 5.0), listOf(2.0, 4.0, 6.0, 8.0, 10.0))!!
        assertEquals(-3.0, w.estimate, 1e-12)
        val se = 1.5811388
        val df = 5.8823529
        assertEquals(-3.0 - StudentT.quantile(0.975, df) * se, w.low, 1e-6)
        assertEquals(-3.0 + StudentT.quantile(0.975, df) * se, w.high, 1e-6)
        assertEquals(2 * (1 - StudentT.cdf(3.0 / se, df)), w.p, 1e-6)
        assertTrue(w.p in 0.09..0.12, "p = ${w.p}")
    }

    @Test fun zeroVarianceIsNotTestable() {
        assertNull(welch(List(20) { 0.5 }, List(20) { 0.5 }))
        assertNull(welch(List(20) { 0.5 }, List(20) { -0.5 }))
    }

    /** 0.3 valence is 0.6 faces, which does not sum exactly: the variance comes out about 1e-33, not 0. */
    @Test fun roundingNoiseIsNotADifference() {
        val faces = 0.3 / 0.5
        assertNull(welch(List(52) { faces }, List(313) { faces }))
        val day = (0.3 + 0.3 + 0.3) / 3 / 0.5
        assertNull(welch(List(52) { faces }, List(313) { if (it % 2 == 0) faces else day }))
    }

    @Test fun tooFewValues() {
        assertNull(welch(listOf(1.0), listOf(1.0, 2.0)))
    }

    @Test fun bhStepUp() {
        assertEquals(listOf(true, false, false, false), benjaminiHochberg(listOf(0.01, 0.04, 0.03, 0.20)))
        assertEquals(listOf(true, true, true), benjaminiHochberg(listOf(0.01, 0.02, 0.03)))
        assertEquals(emptyList(), benjaminiHochberg(emptyList()))
    }
}
