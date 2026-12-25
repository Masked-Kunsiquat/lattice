package com.lattice.features.insights

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

class CalendarDaysTest {
    private val today = LocalDate(2026, 12, 17)

    /** Days after today are not drawn: they are not missed check-ins. */
    @Test fun theCurrentYearStopsAtToday() {
        val days = calendarDays(2026, today)
        assertEquals(LocalDate(2026, 1, 1), days.first())
        assertEquals(today, days.last())
        assertEquals(351, days.size)
    }

    @Test fun pastYearsAreWhole() {
        assertEquals(365, calendarDays(2025, today).size)
        assertEquals(366, calendarDays(2024, today).size)
    }
}
