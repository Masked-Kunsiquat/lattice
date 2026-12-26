package com.lattice.core.ui.text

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

    /** 00:55 on Saturday is not "Saturday night": midnight to 05 is that day's early morning. */
    @Test fun afterMidnightIsEarlyMorning() {
        assertEquals(DayPart.EARLY_MORNING, dayPartOf(0))
        assertEquals(DayPart.EARLY_MORNING, dayPartOf(4))
    }
}
