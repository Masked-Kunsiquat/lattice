package com.lattice.features.settings

import com.lattice.core.data.time.AppClock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

/** A test clock whose time a test moves forward. */
class MovableClock(var instant: Instant, private val zone: TimeZone = TimeZone.UTC) : AppClock {
    override fun now(): Instant = instant
    override fun timeZone(): TimeZone = zone
}
