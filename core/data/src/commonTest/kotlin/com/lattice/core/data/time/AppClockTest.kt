package com.lattice.core.data.time

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class AppClockTest {
    @Test fun todayUsesTheClocksZone() {
        val instant = Instant.parse("2026-12-05T03:30:00Z")
        assertEquals(LocalDate(2026, 12, 4), FixedAppClock(instant, TimeZone.of("America/Chicago")).today())
        assertEquals(LocalDate(2026, 12, 5), FixedAppClock(instant, TimeZone.UTC).today())
    }
}
