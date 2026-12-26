package com.lattice.core.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

@Composable
actual fun systemUses24HourClock(): Boolean {
    var uses24Hour by remember { mutableStateOf(localeUses24HourClock()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { uses24Hour = localeUses24HourClock() }
    return uses24Hour
}

/** A locale's own time pattern has an "a" (AM/PM) only on a 12-hour clock. */
private fun localeUses24HourClock(): Boolean =
    NSDateFormatter.dateFormatFromTemplate("j", options = 0u, locale = NSLocale.currentLocale)?.contains('a') != true
