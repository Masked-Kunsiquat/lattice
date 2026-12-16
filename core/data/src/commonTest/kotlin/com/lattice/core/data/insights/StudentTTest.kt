package com.lattice.core.data.insights

import kotlin.test.Test
import kotlin.test.assertEquals

class StudentTTest {
    @Test fun quantilesMatchTables() {
        assertEquals(12.706205, StudentT.quantile(0.975, 1.0), 1e-4)
        assertEquals(2.570582, StudentT.quantile(0.975, 5.0), 1e-5)
        assertEquals(2.228139, StudentT.quantile(0.975, 10.0), 1e-5)
        assertEquals(2.042272, StudentT.quantile(0.975, 30.0), 1e-5)
    }

    @Test fun cdfMatchesTables() {
        assertEquals(0.949030, StudentT.cdf(2.0, 5.0), 1e-5)
        assertEquals(0.5, StudentT.cdf(0.0, 7.3), 1e-12)
        assertEquals(1 - StudentT.cdf(1.3, 9.0), StudentT.cdf(-1.3, 9.0), 1e-12)
    }

    @Test fun quantileInvertsCdf() {
        for (df in listOf(1.5, 5.88, 13.0, 200.0)) {
            assertEquals(0.975, StudentT.cdf(StudentT.quantile(0.975, df), df), 1e-9)
        }
    }
}
