package com.lattice.core.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

/** A locale's own time pattern has an "a" (AM/PM) only on a 12-hour clock. */
@Composable
actual fun systemUses24HourClock(): Boolean = remember {
    NSDateFormatter.dateFormatFromTemplate("j", options = 0u, locale = NSLocale.currentLocale)?.contains('a') != true
}
