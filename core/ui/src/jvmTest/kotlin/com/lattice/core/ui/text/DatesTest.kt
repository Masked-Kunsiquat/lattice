package com.lattice.core.ui.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** One way to show a date and a time, everywhere (#208). */
class DatesTest {
    private val today = LocalDate(2026, 12, 22)

    @Test fun theYearShowsOnlyOutsideTodays() {
        assertEquals("Dec 4", formatShortDate(LocalDate(2026, 12, 4), today))
        assertEquals("Dec 30, 2025", formatShortDate(LocalDate(2025, 12, 30), LocalDate(2026, 1, 2)))
        assertEquals("Jan 9, 2027", formatShortDate(LocalDate(2027, 1, 9), today))
        assertEquals("Fri, Dec 4", formatWeekdayDate(LocalDate(2026, 12, 4), today))
        assertEquals("Thu, Dec 4, 2025", formatWeekdayDate(LocalDate(2025, 12, 4), today))
        assertEquals("December", monthTitle(today, today))
        assertEquals("October 2025", monthTitle(LocalDate(2025, 10, 3), today))
    }

    /** The same day a week off is no longer "Wednesday"; one long past says which year. */
    @Test fun aRecentDayIsItsWeekday() {
        val wednesday = LocalDate(2026, 12, 16)
        assertEquals("Wednesday", dayLabel(wednesday, wednesday))
        assertEquals("Thursday", dayLabel(LocalDate(2026, 12, 10), wednesday))
        assertEquals("Dec 9", dayLabel(LocalDate(2026, 12, 9), wednesday))
        assertEquals("Dec 18", dayLabel(LocalDate(2026, 12, 18), wednesday))
        assertEquals("Dec 9, 2025", dayLabel(LocalDate(2025, 12, 9), wednesday))
    }

    @Test fun aYearlyDayHasNoYear() {
        assertEquals("Mar 14", formatMonthDay(3, 14))
        assertEquals("Feb 29", formatMonthDay(2, 29))
    }

    @Test fun timesFollowThePhonesClock() {
        val times = listOf(
            LocalTime(0, 5) to ("12:05 AM" to "00:05"),
            LocalTime(9, 30) to ("9:30 AM" to "09:30"),
            LocalTime(12, 0) to ("12:00 PM" to "12:00"),
            LocalTime(21, 5) to ("9:05 PM" to "21:05"),
        )
        for ((time, shown) in times) {
            assertEquals(shown.first, formatTime(time, uses24Hour = false))
            assertEquals(shown.second, formatTime(time, uses24Hour = true))
        }
    }
}
