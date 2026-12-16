package com.lattice.core.data.insights

import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.math.abs
import kotlin.math.round

/** What the list compares days by. */
enum class Metric { MOOD, ENERGY }

/** How far back the list looks, ending today. */
enum class Span { D90, YEAR, ALL }

/** The first day of [this] span ending [today]; for [Span.ALL] the first mood day (null: no data). */
fun Span.start(today: LocalDate, firstMoodDay: LocalDate?): LocalDate? = when (this) {
    Span.D90 -> today.minus(DatePeriod(days = 89))
    Span.YEAR -> today.minus(DatePeriod(days = 364))
    Span.ALL -> firstMoodDay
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

private class Candidate(val subject: RowSubject, val with: List<Double>, val without: List<Double>)

/**
 * The ranked list for [data], which is already the span's days. Rows that pass Benjamini–Hochberg
 * (q = 0.05, over every tested row) are better or worse by sign; tested rows that do not are unclear.
 */
fun buildRows(data: InsightsData, metric: Metric, span: Span): InsightRows {
    val unit = metric.unit()
    val population = data.days.filter { metric.of(it) != null }
    val value = { d: DayFacts -> metric.of(d)!! / unit }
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

    val tested = mutableListOf<Pair<Candidate, Welch>>()
    val unclear = mutableListOf<InsightRow>()
    for (c in candidates) {
        val have = minOf(c.with.size, c.without.size)
        if (have < MIN_DAYS) {
            thin += ThinRow(c.subject, have)
            continue
        }
        val w = welch(c.with, c.without)
        if (w == null) {
            val estimate = c.with.average() - c.without.average()
            unclear += InsightRow(c.subject, c.with.size, c.without.size, estimate, estimate, estimate)
        } else {
            tested += c to w
        }
    }
    val pass = benjaminiHochberg(tested.map { it.second.p })
    val better = mutableListOf<InsightRow>()
    val worse = mutableListOf<InsightRow>()
    tested.forEachIndexed { i, (c, w) ->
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
 * and the search filter name the same number. Null when there is no split (fewer than two distinct values).
 */
fun mostEvenThreshold(values: List<Double>): Double? {
    val distinct = values.map { round(it * 10) / 10 }.distinct().sorted()
    var best: Double? = null
    var bestGap = Int.MAX_VALUE
    for (t in distinct.drop(1)) {
        val above = values.count { it >= t }
        val gap = abs(above - (values.size - above))
        if (gap < bestGap) {
            best = t
            bestGap = gap
        }
    }
    return best
}
