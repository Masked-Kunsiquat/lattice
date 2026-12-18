package com.lattice.features.insights

import com.lattice.core.data.time.AppClock
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** A test clock whose time a test moves forward. */
class MovableClock(var instant: Instant, private val zone: TimeZone = TimeZone.UTC) : AppClock {
    override fun now(): Instant = instant
    override fun timeZone(): TimeZone = zone
}
