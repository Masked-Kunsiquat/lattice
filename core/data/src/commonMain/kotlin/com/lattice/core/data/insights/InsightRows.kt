package com.lattice.core.data.insights

import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import kotlin.math.abs
import kotlin.math.round
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** What the list compares days by. */
enum class Metric { MOOD, ENERGY }

/** How far back the list looks, ending today. */
enum class Span { D90, YEAR, ALL }

/** The first day of [this] span ending [today]; for [Span.ALL] the first day with a mood or energy (null: no data). */
fun Span.start(today: LocalDate, firstDay: LocalDate?): LocalDate? = when (this) {
    Span.D90 -> today.minus(DatePeriod(days = 89))
    Span.YEAR -> today.minus(DatePeriod(days = 364))
    Span.ALL -> firstDay
}

/** What a row is about. */
sealed interface RowSubject {
    /** A tracker; [atLeast] is the threshold of a VALUE row ("7 h or more"), null for had-against-not. */
    data class Tracker(val tracker: TrackerEntity, val atLeast: Double?) : RowSubject
    data class Weekday(val day: DayOfWeek) : RowSubject
}

/** A tested row, in faces (mood) or steps (energy): the difference with its 95% range. */
data class InsightRow(
    val subject: RowSubject,
    val withDays: Int,
    val withoutDays: Int,
    val estimate: Double,
    val low: Double,
    val high: Double,
)

/** A row short of [MIN_DAYS] on a side; [have] is the smaller side. */
data class ThinRow(val subject: RowSubject, val have: Int)

/** The list: rows that hold up, tested rows that do not, and rows with too few days. */
data class InsightRows(
    val better: List<InsightRow>,
    val worse: List<InsightRow>,
    val unclear: List<InsightRow>,
    val thin: List<ThinRow>,
    /** True in the 90-day view, where no weekday can reach [MIN_DAYS]. */
    val weekdaysHidden: Boolean,
)

/** Days needed on each side before a row is tested. */
const val MIN_DAYS = 14

/** One face is 0.5 valence; one energy step is 1.0. */
internal fun Metric.unit(): Double = if (this == Metric.MOOD) 0.5 else 1.0

internal fun Metric.of(day: DayFacts): Double? = if (this == Metric.MOOD) day.mood else day.energy

private class Candidate(val subject: RowSubject, val with: List<DayValue>, val without: List<DayValue>)

/**
 * The ranked list for [data], which is already the span's days. Rows that pass Benjamini–Hochberg
 * (q = 0.05, over every row that met the minimum, a row with no variation counting as p = 1) are
 * better or worse by sign; the others are unclear.
 */
fun buildRows(data: InsightsData, metric: Metric, span: Span): InsightRows {
    val unit = metric.unit()
    val population = data.days.filter { metric.of(it) != null }
    val value = { d: DayFacts -> DayValue(d.date, metric.of(d)!! / unit) }
    val candidates = mutableListOf<Candidate>()
    val thin = mutableListOf<ThinRow>()

    for (tracker in data.trackers) {
        val first = data.firstTrackerDay[tracker.id] ?: continue
        val days = population.filter { it.date >= first }
        if (days.none { tracker.id in it.trackers }) continue
        if (tracker.kind == TrackerKind.VALUE) {
            val valued = days.filter { it.trackers[tracker.id]?.valueSum != null }
            val threshold = mostEvenThreshold(valued.map { it.trackers.getValue(tracker.id).valueSum!! })
            if (threshold == null) {
                thin += ThinRow(RowSubject.Tracker(tracker, null), 0)
                continue
            }
            val (with, without) = valued.partition { it.trackers.getValue(tracker.id).valueSum!! >= threshold }
            candidates += Candidate(RowSubject.Tracker(tracker, threshold), with.map(value), without.map(value))
        } else {
            val (with, without) = days.partition { tracker.id in it.trackers }
            candidates += Candidate(RowSubject.Tracker(tracker, null), with.map(value), without.map(value))
        }
    }
    val weekdaysHidden = span == Span.D90
    if (!weekdaysHidden) {
        for (day in DayOfWeek.entries) {
            val (with, without) = population.partition { it.date.dayOfWeek == day }
            candidates += Candidate(RowSubject.Weekday(day), with.map(value), without.map(value))
        }
    }

    // Every row that met the minimum is in the correction's family; one with no variation can't be
    // tested, so it counts as p = 1 (it never passes, and it still raises the bar for the others).
    val family = mutableListOf<Pair<Candidate, Welch?>>()
    for (c in candidates) {
        val have = minOf(c.with.size, c.without.size)
        if (have < MIN_DAYS) {
            thin += ThinRow(c.subject, have)
            continue
        }
        family += c to compareDays(c.with, c.without)
    }
    val pass = benjaminiHochberg(family.map { it.second?.p ?: 1.0 })
    val better = mutableListOf<InsightRow>()
    val worse = mutableListOf<InsightRow>()
    val unclear = mutableListOf<InsightRow>()
    family.forEachIndexed { i, (c, w) ->
        if (w == null) {
            val estimate = Sample(c.with.map { it.value }).mean - Sample(c.without.map { it.value }).mean
            unclear += InsightRow(c.subject, c.with.size, c.without.size, estimate, estimate, estimate)
            return@forEachIndexed
        }
        val row = InsightRow(c.subject, c.with.size, c.without.size, w.estimate, w.low, w.high)
        when {
            !pass[i] -> unclear += row
            w.estimate > 0 -> better += row
            else -> worse += row
        }
    }
    return InsightRows(
        better = better.sortedByDescending { it.estimate },
        worse = worse.sortedBy { it.estimate },
        unclear = unclear.sortedByDescending { it.withDays },
        thin = thin,
        weekdaysHidden = weekdaysHidden,
    )
}

/**
 * The day value that splits [values] most evenly into "at or above" and "below", ties going to the
 * lower value. Candidates are the values rounded to one decimal place, and days are counted
 * against the rounded threshold as search's `AtLeast` would count them, so the label, the split
 * and the search filter name the same number. Every rounded value is a candidate, the lowest too
 * (raw values can fall on both sides of it); one that leaves a side empty is not a split. Null when
 * none splits.
 */
fun mostEvenThreshold(values: List<Double>): Double? {
    val distinct = values.map { round(it * 10) / 10 }.distinct().sorted()
    var best: Double? = null
    var bestGap = Int.MAX_VALUE
    for (t in distinct) {
        val above = values.count { it >= t }
        if (above == 0 || above == values.size) continue
        val gap = abs(above - (values.size - above))
        if (gap < bestGap) {
            best = t
            bestGap = gap
        }
    }
    return best
}
