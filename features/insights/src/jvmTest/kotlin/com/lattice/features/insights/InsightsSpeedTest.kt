package com.lattice.features.insights

import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.insights.DayFacts
import com.lattice.core.data.insights.InsightsData
import com.lattice.core.data.insights.Metric
import com.lattice.core.data.insights.Span
import com.lattice.core.data.insights.TrackerDayFact
import com.lattice.core.data.insights.buildRows
import com.lattice.core.data.insights.calendarYear
import com.lattice.core.data.insights.trend
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.measureTime
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/**
 * The spec's limit: All time on about 1,400 days and 20 trackers computes in well under a second
 * on the phone. The JVM is faster than the phone, so this bounds a blow-up (anything quadratic),
 * not the phone's exact time; the S10 check with `--ei sample_days 1400` measures that.
 */
class InsightsSpeedTest {
    @Test fun allTimeOnALongJournalIsQuick() {
        val random = Random(58)
        val first = LocalDate(2023, 3, 1)
        val trackers = List(20) { i ->
            TrackerEntity(
                id = i + 1L,
                tag = "t$i",
                label = "t$i",
                emoji = "•",
                kind = if (i % 5 ==
                    0
                ) {
                    TrackerKind.VALUE
                } else {
                    TrackerKind.TOGGLE
                },
                onBoard = true,
                boardOrder = i,
            )
        }
        val days = List(1400) { d ->
            val facts = trackers.filter { random.nextDouble() < 0.4 }.associate { t ->
                val v = if (t.kind == TrackerKind.VALUE) random.nextInt(4, 10).toDouble() else null
                t.id to TrackerDayFact(v ?: 1.0, v)
            }
            DayFacts(first.plus(DatePeriod(days = d)), mood = random.nextDouble(-1.0, 1.0), energy = random.nextDouble(-1.0, 1.0), trackers = facts)
        }
        val data = InsightsData(days, trackers, trackers.associate { it.id to first }, firstContactDay = null, contactDays = emptyMap())
        val today = days.last().date
        buildRows(data, Metric.MOOD, Span.ALL) // warm the JIT once
        val took = measureTime {
            buildRows(data, Metric.MOOD, Span.ALL)
            buildRows(data, Metric.ENERGY, Span.ALL)
            trend(data, Span.ALL, today)
            calendarYear(data, today.year)
        }
        println("All time, 1,400 days x 20 trackers: $took")
        assertTrue(took.inWholeMilliseconds < 500, "took $took")
    }
}
