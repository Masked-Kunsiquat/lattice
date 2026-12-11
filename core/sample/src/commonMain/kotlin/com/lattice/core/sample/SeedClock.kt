package com.lattice.core.sample

import com.lattice.core.data.time.AppClock
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * The seeder's clock: the repositories read "now" from it, and the seeder moves it to each moment it
 * writes, so check-ins (which always save at "now") land on past days. It never reads the system time.
 */
class SeedClock(private var current: Instant, private val zone: TimeZone) : AppClock {
    fun set(at: Instant) {
        current = at
    }

    override fun now(): Instant = current
    override fun timeZone(): TimeZone = zone
}
