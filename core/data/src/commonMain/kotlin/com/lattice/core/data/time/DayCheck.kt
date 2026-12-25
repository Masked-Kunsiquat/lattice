package com.lattice.core.data.time

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/**
 * How long a screen's day loop sleeps from [now]: until the next midnight in [zone], at most a
 * minute (so a clock or zone change shows while the screen stays open) and at least 50 ms (so it
 * can't spin). Shared by every screen that shows "today" while it stays open.
 */
fun untilDayCheck(now: Instant, zone: TimeZone): Duration {
    val midnight = now.toLocalDateTime(zone).date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    return (midnight - now).coerceIn(50.milliseconds, 1.minutes)
}
