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

    /** #126: one shared precision, grown only while a nonzero figure would show as zero (at most three places). */
    @Test fun signedFiguresGrowOnlyWhenOneDecimalHidesADifference() {
        assertEquals(listOf("+0.6", "+0.3", "+0.9"), signedFigures(0.6, 0.3, 0.9))
        assertEquals(listOf("+0.04", "+0.01", "+0.07"), signedFigures(0.04, 0.01, 0.07))
        assertEquals(listOf("+0.30", "+0.02", "+0.58"), signedFigures(0.3, 0.02, 0.58))
        assertEquals(listOf("\u22120.04", "\u22120.07", "\u22120.01"), signedFigures(-0.04, -0.07, -0.01))
        assertEquals(listOf("+0.2", "0.0", "+0.4"), signedFigures(0.2, 0.0, 0.4))
        assertEquals(listOf("+0.010", "+0.004", "+0.020"), signedFigures(0.01, 0.004, 0.02))
        assertEquals(listOf("+0.000", "+0.000", "+0.001"), signedFigures(0.0004, 0.0001, 0.0007))
    }

    @Test fun plainTenthsDropsAZero() {
        assertEquals("7", plainTenths(7.0))
        assertEquals("7.5", plainTenths(7.5))
        assertEquals("7.5", plainTenths(7.46))
    }
}
