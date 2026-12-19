package com.lattice.core.data.insights

import com.lattice.core.data.db.entities.TrackerEntity
import kotlinx.datetime.LocalDate

/** A tracker on one day: [total] = sum(coalesce(value, 1)); [valueSum] = the sum of real values, null if none. */
data class TrackerDayFact(val total: Double, val valueSum: Double?)

/**
 * One day's facts: mean mood and energy (null when no entry that day has one) and each tracker's
 * totals. Health Connect (Phase 4) adds its facts here; the statistics never ask where one came from.
 */
data class DayFacts(
    val date: LocalDate,
    val mood: Double?,
    val energy: Double?,
    val trackers: Map<Long, TrackerDayFact>,
    /** The valence of the day's newest entry with a mood. For the calendar's tie only; the statistics never read it. */
    val lastMood: Double? = null,
)

/** Everything Insights reads for one range of days. */
data class InsightsData(
    /** Ascending; only days with at least one entry. */
    val days: List<DayFacts>,
    /** Every tracker, archived ones included. */
    val trackers: List<TrackerEntity>,
    /** Each tracker's first event day, over all time. */
    val firstTrackerDay: Map<Long, LocalDate>,
    /** The first day anyone was marked "with", over all time. */
    val firstContactDay: LocalDate?,
    /** Person id to the days in range they were marked "with". */
    val contactDays: Map<Long, Set<LocalDate>>,
)
