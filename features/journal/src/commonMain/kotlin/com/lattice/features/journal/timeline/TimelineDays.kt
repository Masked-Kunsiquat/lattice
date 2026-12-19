package com.lattice.features.journal.timeline

import com.lattice.features.journal.entry.formatDate
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus

/** A day heading's date: "Tue 15 Dec", with the year only outside [today]'s year (#129). */
internal fun headingDate(date: LocalDate, today: LocalDate): String {
    val full = formatDate(date)
    return if (date.year == today.year) full.substringBeforeLast(' ') else full
}

/** The strip's page [page]: page 0 is the 7 days ending [today], page n the 7 days 7·n days earlier, oldest first. */
internal fun weekOf(page: Int, today: LocalDate): List<LocalDate> =
    (6 downTo 0).map { today.minus(DatePeriod(days = 7 * page + it)) }

/** How many strip pages reach back to [firstDay]'s week; at least one, today's. */
internal fun weekCount(firstDay: LocalDate?, today: LocalDate): Int =
    if (firstDay == null) 1 else maxOf(0, firstDay.daysUntil(today)) / 7 + 1

/**
 * The flipped list's index of [date]'s heading, or of the nearest earlier day with entries; null
 * when there is none. The list holds each day, newest first, as its rows and then its heading.
 */
internal fun listIndexOf(date: LocalDate, days: List<DaySection>): Int? {
    var index = 0
    for (day in days) {
        index += day.items.size
        if (day.date <= date) return index
        index++
    }
    return null
}

private val MONTHS = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)

/** The timeline's title: [date]'s month, with the year only outside [today]'s year ("December", "October 2025"). */
internal fun monthTitle(date: LocalDate, today: LocalDate): String {
    val month = MONTHS[date.month.ordinal]
    return if (date.year == today.year) month else "$month ${date.year}"
}
