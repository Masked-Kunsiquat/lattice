package com.lattice.core.data.insights

import com.lattice.core.data.mood.Face
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** [year]'s days with a mood, each as its nearest face. */
fun calendarYear(data: InsightsData, year: Int): Map<LocalDate, Face> =
    data.days.filter { it.date.year == year && it.mood != null }.associate { it.date to Face.ofDay(it.mood!!, it.lastMood ?: it.mood) }

/**
 * One trend bucket from [start]: the mean of its days' moods and the 25th and 75th percentiles
 * (valence units). All null when no day in it has a mood: the line has a gap there.
 */
data class TrendPoint(val start: LocalDate, val mean: Double?, val p25: Double?, val p75: Double?)

/**
 * The trend, oldest first. [Span.D90]: 13 weeks, the last ending [today]. [Span.YEAR]: the calendar
 * months from the one holding the span's first day to [today]'s. [Span.ALL]: the months from the
 * first day in [data]; none for an empty journal.
 */
fun trend(data: InsightsData, span: Span, today: LocalDate): List<TrendPoint> {
    // A span ends today: a later date (a clock moved back, an import) never joins the current bucket.
    val moods = data.days.filter { it.mood != null && it.date <= today }
    val starts: List<Pair<LocalDate, LocalDate>> = when (span) {
        Span.D90 -> (12 downTo 0).map { k ->
            val start = today.minus(DatePeriod(days = 6 + 7 * k))
            start to start.plus(DatePeriod(days = 6))
        }

        Span.YEAR -> months(firstOfMonth(today.minus(DatePeriod(days = 364))), today)

        Span.ALL -> data.days.firstOrNull()?.let { months(firstOfMonth(it.date), today) }.orEmpty()
    }
    return starts.map { (start, end) ->
        val values = moods.filter { it.date in start..end }.map { it.mood!! }.sorted()
        if (values.isEmpty()) {
            TrendPoint(start, null, null, null)
        } else {
            TrendPoint(start, values.average(), percentile(values, 0.25), percentile(values, 0.75))
        }
    }
}

private fun firstOfMonth(date: LocalDate) = LocalDate(date.year, date.month, 1)

/** Each calendar month from [first] (a first of the month) through the one holding [last], with its last day. */
private fun months(first: LocalDate, last: LocalDate): List<Pair<LocalDate, LocalDate>> =
    generateSequence(first) { it.plus(DatePeriod(months = 1)) }
        .takeWhile { it <= last }
        .map { it to it.plus(DatePeriod(months = 1)).minus(DatePeriod(days = 1)) }
        .toList()

/** The [p] percentile of [sorted] by linear interpolation between closest ranks. */
private fun percentile(sorted: List<Double>, p: Double): Double {
    val h = (sorted.size - 1) * p
    val lo = h.toInt()
    val hi = minOf(lo + 1, sorted.size - 1)
    return sorted[lo] + (h - lo) * (sorted[hi] - sorted[lo])
}
