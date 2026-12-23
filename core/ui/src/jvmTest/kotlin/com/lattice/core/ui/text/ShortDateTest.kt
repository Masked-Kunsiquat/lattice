package com.lattice.core.ui.text

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** The short date: no year in today's year, the year in any other. */
class ShortDateTest {
    @Test fun thisYearHasNoYear() {
        assertEquals("Dec 4", formatShortDate(LocalDate(2026, 12, 4), LocalDate(2026, 12, 23)))
    }

    @Test fun anotherYearHasItsYear() {
        assertEquals("Dec 30, 2025", formatShortDate(LocalDate(2025, 12, 30), LocalDate(2026, 1, 2)))
        assertEquals("Jan 9, 2027", formatShortDate(LocalDate(2027, 1, 9), LocalDate(2026, 12, 30)))
    }
}
