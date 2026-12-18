package com.lattice.core.ui.text

import kotlin.test.Test
import kotlin.test.assertEquals

class TenthsTest {
    @Test fun signedTenthsKeepsTheSign() {
        assertEquals("+0.6", signedTenths(0.6))
        assertEquals("\u22120.3", signedTenths(-0.3))
        assertEquals("+0.0", signedTenths(0.04))
        assertEquals("\u22120.0", signedTenths(-0.04))
        assertEquals("+0.3", signedTenths(0.25))
        assertEquals("\u22120.3", signedTenths(-0.25))
        assertEquals("0.0", signedTenths(0.0))
        assertEquals("+1.0", signedTenths(1.0))
    }

    @Test fun plainTenthsDropsAZero() {
        assertEquals("7", plainTenths(7.0))
        assertEquals("7.5", plainTenths(7.5))
        assertEquals("7.5", plainTenths(7.46))
    }
}
