package com.lattice.core.ui.text

import androidx.compose.runtime.Composable
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.day_afternoon
import com.lattice.core.ui.resources.day_early_morning
import com.lattice.core.ui.resources.day_evening
import com.lattice.core.ui.resources.day_morning
import com.lattice.core.ui.resources.day_night
import com.lattice.core.ui.resources.day_part
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import org.jetbrains.compose.resources.stringResource

/**
 * The part of the day an entry is for (#125): early morning 00–05, morning 05–12, afternoon 12–17,
 * evening 17–22, night 22–24. Night stops at midnight, so 00:55 on Saturday is never "Saturday night".
 */
enum class DayPart { EARLY_MORNING, MORNING, AFTERNOON, EVENING, NIGHT }

fun dayPartOf(hour: Int): DayPart = when (hour) {
    in 0..4 -> DayPart.EARLY_MORNING
    in 5..11 -> DayPart.MORNING
    in 12..16 -> DayPart.AFTERNOON
    in 17..21 -> DayPart.EVENING
    else -> DayPart.NIGHT
}

private val WEEKDAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** [date]'s weekday when it is [today] or up to 6 days before, otherwise "Dec 4" (a later date too). */
fun dayLabel(date: LocalDate, today: LocalDate): String =
    if (date.daysUntil(today) in 0..6) WEEKDAYS[date.dayOfWeek.isoDayNumber - 1] else "${MONTHS[date.month.ordinal]} ${date.day}"

/** "Tuesday evening" or "Dec 4 evening", for the save moment's "Logged · …". */
@Composable
fun loggedWhen(at: LocalDateTime, today: LocalDate): String {
    val part = when (dayPartOf(at.hour)) {
        DayPart.EARLY_MORNING -> Res.string.day_early_morning
        DayPart.MORNING -> Res.string.day_morning
        DayPart.AFTERNOON -> Res.string.day_afternoon
        DayPart.EVENING -> Res.string.day_evening
        DayPart.NIGHT -> Res.string.day_night
    }
    return stringResource(Res.string.day_part, dayLabel(at.date, today), stringResource(part))
}
