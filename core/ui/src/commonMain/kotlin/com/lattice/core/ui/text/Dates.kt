package com.lattice.core.ui.text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.lattice.core.data.time.SHORT_MONTHS
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.daysUntil

// How every screen shows a date and a time (#208). A year shows only when it isn't today's.

private val WEEKDAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val MONTHS = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)

/** "Mar", for month 3. */
fun shortMonth(month: Int): String = SHORT_MONTHS[month - 1]

/** "Dec 4": a day that comes back every year. */
fun formatMonthDay(month: Int, day: Int): String = "${shortMonth(month)} $day"

/** "Dec 4" in [today]'s year, "Dec 4, 2025" in any other year. */
fun formatShortDate(date: LocalDate, today: LocalDate): String {
    val monthDay = formatMonthDay(date.month.ordinal + 1, date.day)
    return if (date.year == today.year) monthDay else "$monthDay, ${date.year}"
}

/** "Fri, Dec 4", with the year outside [today]'s: an entry's day, where the weekday helps. */
fun formatWeekdayDate(date: LocalDate, today: LocalDate): String = "${weekday(date).take(3)}, ${formatShortDate(date, today)}"

/** [date]'s weekday when it is [today] or up to 6 days before, otherwise as [formatShortDate] (a later date too). */
fun dayLabel(date: LocalDate, today: LocalDate): String = if (date.daysUntil(today) in 0..6) weekday(date) else formatShortDate(date, today)

/** The timeline's title: [date]'s month, with the year only outside [today]'s ("December", "October 2025"). */
fun monthTitle(date: LocalDate, today: LocalDate): String {
    val month = MONTHS[date.month.ordinal]
    return if (date.year == today.year) month else "$month ${date.year}"
}

private fun weekday(date: LocalDate): String = WEEKDAYS[date.dayOfWeek.ordinal]

/** Whether the phone shows times on a 24-hour clock; `App` provides the system's setting. */
val LocalUses24HourClock = staticCompositionLocalOf { false }

/** "9:05 PM", or "21:05" on a 24-hour clock. */
fun formatTime(time: LocalTime, uses24Hour: Boolean): String {
    val minute = time.minute.toString().padStart(2, '0')
    if (uses24Hour) return "${time.hour.toString().padStart(2, '0')}:$minute"
    val hour = if (time.hour % 12 == 0) 12 else time.hour % 12
    return "$hour:$minute ${if (time.hour < 12) "AM" else "PM"}"
}

/** [time] as this phone shows times. */
@Composable
fun timeText(time: LocalTime): String = formatTime(time, LocalUses24HourClock.current)
