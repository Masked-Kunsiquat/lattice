package com.lattice.core.data.time

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class DayCheckTest {
    /** The day is looked at again at least every minute, so a clock or zone jump shows while the screen stays open. */
    @Test fun theDayIsCheckedAtLeastEveryMinute() {
        assertEquals(1.minutes, untilDayCheck(Instant.parse("2026-12-03T10:00:00Z"), TimeZone.UTC))
        assertEquals(100.milliseconds, untilDayCheck(Instant.parse("2026-12-03T23:59:59.900Z"), TimeZone.UTC))
        // A moment before midnight still waits at least 50 ms, so the loop can't spin.
        assertEquals(50.milliseconds, untilDayCheck(Instant.parse("2026-12-03T23:59:59.999Z"), TimeZone.UTC))
    }
}
