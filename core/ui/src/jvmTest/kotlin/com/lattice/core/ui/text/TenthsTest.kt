package com.lattice.core.ui.text

import kotlin.test.Test
import kotlin.test.assertEquals

class TenthsTest {
    @Test fun signedFiguresKeepTheSign() {
        assertEquals(listOf("+0.6"), signedFigures(0.6))
        assertEquals(listOf("\u22120.3"), signedFigures(-0.3))
        assertEquals(listOf("+0.3"), signedFigures(0.25))
        assertEquals(listOf("\u22120.3"), signedFigures(-0.25))
        assertEquals(listOf("0.0"), signedFigures(0.0))
        assertEquals(listOf("+1.0"), signedFigures(1.0))
        assertEquals(listOf("+12.5"), signedFigures(12.46))
    }

    /** #126 (owner's ruling): only the estimate decides; two places when one would show it as zero, never more. */
    @Test fun signedFiguresGrowOnlyWhenOneDecimalHidesTheEstimate() {
        assertEquals(listOf("+0.6", "+0.3", "+0.9"), signedFigures(0.6, 0.3, 0.9))
        assertEquals(listOf("+0.04", "+0.01", "+0.07"), signedFigures(0.04, 0.01, 0.07))
        assertEquals(listOf("\u22120.04", "\u22120.07", "\u22120.01"), signedFigures(-0.04, -0.07, -0.01))
        // A range end that rounds to zero does not change an ordinary row.
        assertEquals(listOf("+0.3", "+0.0", "+0.6"), signedFigures(0.3, 0.02, 0.58))
        assertEquals(listOf("+0.2", "0.0", "+0.4"), signedFigures(0.2, 0.0, 0.4))
        assertEquals(listOf("0.0", "\u22120.1", "+0.1"), signedFigures(0.0, -0.1, 0.1))
        // Two places at most.
        assertEquals(listOf("+0.00", "+0.00", "+0.01"), signedFigures(0.004, 0.001, 0.007))
    }

    @Test fun plainTenthsDropsAZero() {
        assertEquals("7", plainTenths(7.0))
        assertEquals("7.5", plainTenths(7.5))
        assertEquals("7.5", plainTenths(7.46))
    }
}
