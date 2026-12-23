package com.lattice.core.ui.text

import kotlinx.datetime.LocalDate

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** "Dec 4" in [today]'s year, "Dec 4, 2025" in any other year. */
fun formatShortDate(date: LocalDate, today: LocalDate): String {
    val monthDay = "${MONTHS[date.month.ordinal]} ${date.day}"
    return if (date.year == today.year) monthDay else "$monthDay, ${date.year}"
}
