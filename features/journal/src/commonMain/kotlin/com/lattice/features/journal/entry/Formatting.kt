package com.lattice.features.journal.entry

import kotlinx.datetime.LocalDate

private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** `Fri 4 Dec 2026`. */
internal fun formatDate(date: LocalDate): String =
    "${DAYS[date.dayOfWeek.ordinal]} ${date.day} ${MONTHS[date.month.ordinal]} ${date.year}"

/** `Fri 4 Dec` in [today]'s year, `Fri 4 Dec 2025` in any other. */
internal fun formatEntryDate(date: LocalDate, today: LocalDate): String =
    if (date.year == today.year) "${DAYS[date.dayOfWeek.ordinal]} ${date.day} ${MONTHS[date.month.ordinal]}" else formatDate(date)

/** `09:05` (24-hour, matching the time picker). */
internal fun formatTime(hour: Int, minute: Int): String =
    "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
