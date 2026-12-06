package com.lattice.core.data.reminders

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Instant

enum class SkipReason { ALREADY_SENT, PAUSED, NOTHING_TO_SEND, NOT_PERMITTED, ENTRY_EXISTS, DAY_CHANGED }

sealed interface DigestDecision {
    data object Send : DigestDecision
    data class Skip(val reason: SkipReason) : DigestDecision
}

object DigestRules {
    /**
     * The wait until the next run of a daily slot at [minuteOfDay] in [zone]. Zero when today's slot
     * has passed and nothing ran today (catch up now); otherwise the time to the next slot
     * strictly after [now]. A slot inside a DST gap resolves forward.
     */
    fun nextRun(now: Instant, zone: TimeZone, minuteOfDay: Int, lastRunOn: LocalDate?): Duration {
        val today = now.toLocalDateTime(zone).date
        val time = LocalTime(minuteOfDay / 60, minuteOfDay % 60)
        val slot = LocalDateTime(today, time).toInstant(zone)
        if (slot > now) return slot - now
        if (lastRunOn != today) return Duration.ZERO
        val tomorrow = LocalDateTime(today.plus(1, DateTimeUnit.DAY), time).toInstant(zone)
        return tomorrow - now
    }

    /**
     * Whether today's slot at [minuteOfDay] in [zone] has come. A run that wakes before it was
     * meant for an earlier day (Doze held yesterday's run past midnight) or woke early: it must
     * not decide or record today, or today's slot would never fire.
     */
    fun slotReached(now: Instant, zone: TimeZone, minuteOfDay: Int): Boolean {
        val today = now.toLocalDateTime(zone).date
        val slot = LocalDateTime(today, LocalTime(minuteOfDay / 60, minuteOfDay % 60)).toInstant(zone)
        return slot <= now
    }
}

fun decideDigest(
    today: LocalDate,
    lastSentOn: LocalDate?,
    pausedUntil: LocalDate?,
    notifyCount: Int,
    permitted: Boolean,
): DigestDecision = when {
    lastSentOn == today -> DigestDecision.Skip(SkipReason.ALREADY_SENT)
    pausedUntil != null && today < pausedUntil -> DigestDecision.Skip(SkipReason.PAUSED)
    notifyCount <= 0 -> DigestDecision.Skip(SkipReason.NOTHING_TO_SEND)
    !permitted -> DigestDecision.Skip(SkipReason.NOT_PERMITTED)
    else -> DigestDecision.Send
}

fun decideCheckInReminder(
    today: LocalDate,
    lastSentOn: LocalDate?,
    entriesToday: Int,
    permitted: Boolean,
): DigestDecision = when {
    lastSentOn == today -> DigestDecision.Skip(SkipReason.ALREADY_SENT)
    entriesToday > 0 -> DigestDecision.Skip(SkipReason.ENTRY_EXISTS)
    !permitted -> DigestDecision.Skip(SkipReason.NOT_PERMITTED)
    else -> DigestDecision.Send
}

/**
 * A worker decides with the day it read at the start of its run, then does database work. If the
 * day changed meanwhile ([today] is not [decidedOn]), a Send becomes Skip(DAY_CHANGED): the
 * worker records [decidedOn] and queues the next run, which decides the new day fresh. Posting late would record yesterday and allow a second alert today.
 */
fun confirmSameDay(decision: DigestDecision, decidedOn: LocalDate, today: LocalDate): DigestDecision =
    if (decision == DigestDecision.Send && today != decidedOn) DigestDecision.Skip(SkipReason.DAY_CHANGED) else decision
