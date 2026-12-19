package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import com.lattice.core.data.db.entities.TrackerEntity

/**
 * One day's mean mood and energy; a mean is null when no entry that day has one. [lastMood] is the
 * valence of the day's newest entry that has one (by `occurred_at`, then id), null when none does.
 */
data class DayMoodRow(val date: String, val mood: Double?, val energy: Double?, val lastMood: Double?)

/** A tracker's total for one day: [total] counts a bare tap as 1; [valueSum] adds only real values (null if none). */
data class TrackerTotalRow(val date: String, val trackerId: Long, val total: Double, val valueSum: Double?)

/** The first day a tracker has any event, over all time. */
data class FirstTrackerDayRow(val trackerId: Long, val date: String)

/** A day someone was with the owner: from `entry_contacts` only, never mentions. */
data class ContactDayRow(val personId: Long, val date: String)

/** Insights (#58): per-day facts. Dates are ISO `local_date` strings, compared as text. */
@Dao
interface InsightsDao {
    @Query(
        "SELECT local_date AS date, avg(valence) AS mood, avg(energy) AS energy, " +
            "(SELECT e2.valence FROM entries e2 WHERE e2.local_date = entries.local_date AND e2.valence IS NOT NULL " +
            "ORDER BY e2.occurred_at DESC, e2.id DESC LIMIT 1) AS lastMood FROM entries " +
            "WHERE local_date BETWEEN :from AND :to GROUP BY local_date ORDER BY local_date",
    )
    suspend fun dayMoods(from: String, to: String): List<DayMoodRow>

    @Query(
        "SELECT en.local_date AS date, te.tracker_id AS trackerId, sum(coalesce(te.value, 1)) AS total, " +
            "sum(te.value) AS valueSum FROM tracker_events te JOIN entries en ON en.id = te.entry_id " +
            "WHERE en.local_date BETWEEN :from AND :to GROUP BY en.local_date, te.tracker_id",
    )
    suspend fun trackerTotals(from: String, to: String): List<TrackerTotalRow>

    @Query(
        "SELECT te.tracker_id AS trackerId, min(en.local_date) AS date FROM tracker_events te " +
            "JOIN entries en ON en.id = te.entry_id GROUP BY te.tracker_id",
    )
    suspend fun firstTrackerDays(): List<FirstTrackerDayRow>

    @Query("SELECT min(en.local_date) FROM entry_contacts ec JOIN entries en ON en.id = ec.entry_id")
    suspend fun firstContactDay(): String?

    @Query(
        "SELECT DISTINCT ec.person_id AS personId, en.local_date AS date FROM entry_contacts ec " +
            "JOIN entries en ON en.id = ec.entry_id WHERE en.local_date BETWEEN :from AND :to",
    )
    suspend fun contactDays(from: String, to: String): List<ContactDayRow>

    @Query("SELECT min(local_date) FROM entries WHERE valence IS NOT NULL OR energy IS NOT NULL")
    suspend fun firstInsightDay(): String?

    @Query("SELECT * FROM trackers ORDER BY board_order, id")
    suspend fun trackers(): List<TrackerEntity>
}
