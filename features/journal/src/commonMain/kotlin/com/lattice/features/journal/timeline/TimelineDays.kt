package com.lattice.features.journal.timeline

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus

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
