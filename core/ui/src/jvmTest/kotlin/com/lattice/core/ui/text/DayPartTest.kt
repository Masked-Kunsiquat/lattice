package com.lattice.core.ui.text

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** "Logged · Tuesday evening" (#125): the part of the day, and the day itself. */
class DayPartTest {
    @Test fun partsOfTheDay() {
        assertEquals(DayPart.MORNING, dayPartOf(5))
        assertEquals(DayPart.MORNING, dayPartOf(11))
        assertEquals(DayPart.AFTERNOON, dayPartOf(12))
        assertEquals(DayPart.AFTERNOON, dayPartOf(16))
        assertEquals(DayPart.EVENING, dayPartOf(17))
        assertEquals(DayPart.EVENING, dayPartOf(21))
        assertEquals(DayPart.NIGHT, dayPartOf(22))
        assertEquals(DayPart.NIGHT, dayPartOf(23))
    }

    /** Dec 16 2026 is a Wednesday. Within the last 6 days a weekday names it; older, a date. */
    @Test fun aRecentDayIsItsWeekday() {
        val today = LocalDate(2026, 12, 16)
        assertEquals("Wednesday", dayLabel(today, today))
        assertEquals("Thursday", dayLabel(LocalDate(2026, 12, 10), today))
        assertEquals("Dec 9", dayLabel(LocalDate(2026, 12, 9), today))
    }

    /** A date after today (a clock that moved back) is never a weekday from next week. */
    @Test fun aFutureDayIsADate() {
        assertEquals("Dec 18", dayLabel(LocalDate(2026, 12, 18), LocalDate(2026, 12, 16)))
    }

    /** 00:55 on Saturday is not "Saturday night": midnight to 05 is that day's early morning. */
    @Test fun afterMidnightIsEarlyMorning() {
        assertEquals(DayPart.EARLY_MORNING, dayPartOf(0))
        assertEquals(DayPart.EARLY_MORNING, dayPartOf(4))
    }
}
