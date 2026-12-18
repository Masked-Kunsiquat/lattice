package com.lattice.core.data.insights

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.repository.dataCall
import com.lattice.core.data.repository.readTransaction
import com.lattice.core.data.util.DataResult
import kotlinx.datetime.LocalDate

/** Insights (#58): per-day facts for a range. Never logs what it reads. */
class InsightsRepository(private val db: LatticeDatabase) {
    private val dao = db.insightsDao()

    /** The facts for [from]..[to] inclusive, read in one transaction. */
    suspend fun load(from: LocalDate, to: LocalDate): DataResult<InsightsData> = dataCall { read(from, to) }

    /**
     * [personId]'s "Days with them" line (mood, all time through [today]), for the person page:
     * [PersonLine.None] until anyone has been marked "with". A mention never counts.
     */
    suspend fun personLine(personId: Long, today: LocalDate): DataResult<PersonLine> = dataCall {
        val first = dao.firstContactDay()?.let(LocalDate::parse) ?: return@dataCall PersonLine.None
        com.lattice.core.data.insights.personLine(read(first, today), personId)
    }

    private suspend fun read(from: LocalDate, to: LocalDate): InsightsData {
        val a = from.toString()
        val b = to.toString()
        return db.readTransaction {
            val totals = dao.trackerTotals(a, b).groupBy { it.date }
            InsightsData(
                days = dao.dayMoods(a, b).map { row ->
                    DayFacts(
                        date = LocalDate.parse(row.date),
                        mood = row.mood,
                        energy = row.energy,
                        trackers = totals[row.date].orEmpty().associate { it.trackerId to TrackerDayFact(it.total, it.valueSum) },
                    )
                },
                trackers = dao.trackers(),
                firstTrackerDay = dao.firstTrackerDays().associate { it.trackerId to LocalDate.parse(it.date) },
                firstContactDay = dao.firstContactDay()?.let(LocalDate::parse),
                contactDays = dao.contactDays(a, b).groupBy({ it.personId }, { LocalDate.parse(it.date) }).mapValues { it.value.toSet() },
            )
        }
    }

    /**
     * The first day with a mood or an energy, for the "All time" span; null for a journal with neither.
     * Energy counts on its own: a restored entry may carry energy and no mood.
     */
    suspend fun firstInsightDay(): DataResult<LocalDate?> = dataCall { dao.firstInsightDay()?.let(LocalDate::parse) }
}
