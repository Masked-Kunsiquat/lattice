package com.lattice.core.data.reminders

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class DigestRulesTest {
    private val utc = TimeZone.UTC
    private val d = LocalDate(2026, 12, 4)
    private val noon = Instant.parse("2026-12-04T12:00:00Z")

    @Test fun nextRunLaterToday() {
        assertEquals(7.hours, DigestRules.nextRun(noon, utc, 19 * 60, null))
    }

    @Test fun nextRunTomorrowWhenSentToday() {
        assertEquals(21.hours, DigestRules.nextRun(noon, utc, 9 * 60, d))
    }

    @Test fun nextRunZeroWhenSlotPassedAndNotSent() {
        assertEquals(Duration.ZERO, DigestRules.nextRun(noon, utc, 9 * 60, null))
        assertEquals(Duration.ZERO, DigestRules.nextRun(noon, utc, 9 * 60, LocalDate(2026, 12, 3)))
    }

    @Test fun nextRunAcrossDstSpringForward() {
        val ny = TimeZone.of("America/New_York")
        val now = Instant.parse("2027-03-14T05:00:00Z") // 00:00 EST
        val wait = DigestRules.nextRun(now, ny, 2 * 60 + 30, null)
        assertTrue(wait > Duration.ZERO)
        assertEquals(LocalDate(2027, 3, 14), (now + wait).toLocalDateTime(ny).date)
    }

    @Test fun slotReachedOnlyFromTodaysSlot() {
        // 00:30 after a night Doze held yesterday's 19:00 run: today's slot is still ahead.
        assertFalse(DigestRules.slotReached(Instant.parse("2026-12-05T00:30:00Z"), utc, 19 * 60))
        assertTrue(DigestRules.slotReached(Instant.parse("2026-12-04T19:00:00Z"), utc, 19 * 60))
        assertTrue(DigestRules.slotReached(Instant.parse("2026-12-04T23:59:00Z"), utc, 19 * 60))
        assertFalse(DigestRules.slotReached(Instant.parse("2026-12-04T18:59:00Z"), utc, 19 * 60))
    }

    @Test fun nextRunAfterZoneChangeUsesNewZone() {
        val tokyo = TimeZone.of("Asia/Tokyo") // 21:00 there at noon UTC
        assertEquals(22.hours, DigestRules.nextRun(noon, tokyo, 19 * 60, d))
    }

    private fun digest(last: LocalDate? = null, paused: LocalDate? = null, count: Int = 1, permitted: Boolean = true) =
        decideDigest(d, last, paused, count, permitted)

    @Test fun skipsWhenAlreadySentFirst() {
        assertEquals(DigestDecision.Skip(SkipReason.ALREADY_SENT), digest(last = d, paused = LocalDate(2026, 12, 9), count = 0, permitted = false))
    }

    @Test fun skipsWhenPaused() {
        assertEquals(DigestDecision.Skip(SkipReason.PAUSED), digest(paused = LocalDate(2026, 12, 5), count = 0, permitted = false))
        assertEquals(DigestDecision.Send, digest(paused = d))
    }

    @Test fun skipsWhenNothingToSend() {
        assertEquals(DigestDecision.Skip(SkipReason.NOTHING_TO_SEND), digest(count = 0, permitted = false))
    }

    @Test fun skipsWhenNotPermitted() {
        assertEquals(DigestDecision.Skip(SkipReason.NOT_PERMITTED), digest(permitted = false))
    }

    @Test fun sendsWhenAllClear() {
        assertEquals(DigestDecision.Send, digest(last = LocalDate(2026, 12, 3)))
    }

    @Test fun decideCheckInReminderSkipsWhenAnyEntryToday() {
        assertEquals(DigestDecision.Skip(SkipReason.ALREADY_SENT), decideCheckInReminder(d, d, 0, true))
        assertEquals(DigestDecision.Skip(SkipReason.ENTRY_EXISTS), decideCheckInReminder(d, null, 1, true))
        assertEquals(DigestDecision.Skip(SkipReason.NOT_PERMITTED), decideCheckInReminder(d, null, 0, false))
        assertEquals(DigestDecision.Send, decideCheckInReminder(d, null, 0, true))
    }

    @Test fun aSendDecidedYesterdayIsSkippedAfterMidnight() {
        val next = LocalDate(2026, 12, 5)
        assertEquals(DigestDecision.Skip(SkipReason.DAY_CHANGED), confirmSameDay(DigestDecision.Send, decidedOn = d, today = next))
        assertEquals(DigestDecision.Send, confirmSameDay(DigestDecision.Send, decidedOn = d, today = d))
        val skip = DigestDecision.Skip(SkipReason.PAUSED)
        assertEquals(skip, confirmSameDay(skip, decidedOn = d, today = next))
    }
}
