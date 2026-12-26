package com.lattice.features.people

import androidx.compose.runtime.Composable
import com.lattice.core.ui.text.formatShortDate
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.last_with_days
import com.lattice.features.people.resources.last_with_months
import com.lattice.features.people.resources.last_with_never
import com.lattice.features.people.resources.last_with_today
import com.lattice.features.people.resources.last_with_weeks
import com.lattice.features.people.resources.last_with_yesterday
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * When they were last "with": "Today", "Yesterday", "3 days ago", "2 weeks ago" (from 14 days),
 * "2 months ago" (from 60 days), the date from a year on, and "Never" for none. A date after
 * [today] (the clock moved back) reads "Today".
 */
@Composable
internal fun formatLastWith(date: LocalDate?, today: LocalDate): String {
    if (date == null) return stringResource(Res.string.last_with_never)
    val days = date.daysUntil(today)
    return when {
        days <= 0 -> stringResource(Res.string.last_with_today)
        days == 1 -> stringResource(Res.string.last_with_yesterday)
        days < 14 -> pluralStringResource(Res.plurals.last_with_days, days, days)
        days < 60 -> (days / 7).let { pluralStringResource(Res.plurals.last_with_weeks, it, it) }
        days < 365 -> (days / 30).let { pluralStringResource(Res.plurals.last_with_months, it, it) }
        else -> formatShortDate(date, today)
    }
}
