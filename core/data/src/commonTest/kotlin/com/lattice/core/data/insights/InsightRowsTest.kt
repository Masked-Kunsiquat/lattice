package com.lattice.core.data.insights

import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.measureTime
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class InsightRowsTest {
    private val start = LocalDate(2026, 1, 1)
    private fun day(i: Int) = start.plus(DatePeriod(days = i))
    private fun tracker(id: Long, kind: TrackerKind = TrackerKind.TOGGLE) =
        TrackerEntity(id, "t$id", "T$id", "•", kind, onBoard = true, boardOrder = id.toInt())

    private fun data(days: List<DayFacts>, trackers: List<TrackerEntity>, first: Map<Long, LocalDate> = trackers.associate { it.id to start }) =
        InsightsData(days, trackers, first, null, emptyMap())

    private fun all(r: InsightRows) = r.better + r.worse + r.unclear

    private fun trackerRow(r: InsightRows, id: Long) =
        all(r).single { (it.subject as? RowSubject.Tracker)?.tracker?.id == id }

    @Test fun toggleThatHoldsUpIsBetterInFaces() {
        val days = (0 until 60).map { i ->
            val had = i % 2 == 0
            val alt = (i / 2) % 2 == 0
            val mood = if (had) (if (alt) 0.5 else 1.0) else (if (alt) -0.5 else 0.0)
            DayFacts(day(i), mood, null, if (had) mapOf(1L to TrackerDayFact(1.0, null)) else emptyMap())
        }
        val rows = buildRows(data(days, listOf(tracker(1))), Metric.MOOD, Span.YEAR)
        val row = rows.better.single()
        assertEquals(2.0, row.estimate, 1e-9)
        assertTrue(row.low > 0)
        assertEquals(30, row.withDays)
        assertEquals(30, row.withoutDays)
    }

    @Test fun countTrackerIsHadVsNot() {
        val days = (0 until 40).map { i ->
            DayFacts(day(i), (i % 5) * 0.2 - 0.4, null, if (i < 20) mapOf(1L to TrackerDayFact(3.0, null)) else emptyMap())
        }
        val row = trackerRow(buildRows(data(days, listOf(tracker(1, TrackerKind.COUNT))), Metric.MOOD, Span.YEAR), 1)
        assertNull((row.subject as RowSubject.Tracker).atLeast)
        assertEquals(20, row.withDays)
    }

    @Test fun fewerThanFourteenIsThin() {
        val days = (0 until 40).map { i ->
            DayFacts(day(i), (i % 3) * 0.5 - 0.5, null, if (i < 13) mapOf(1L to TrackerDayFact(1.0, null)) else emptyMap())
        }
        val rows = buildRows(data(days, listOf(tracker(1))), Metric.MOOD, Span.YEAR)
        val thin = rows.thin.single { (it.subject as? RowSubject.Tracker)?.tracker?.id == 1L }
        assertEquals(13, thin.have)
    }

    @Test fun populationStartsAtTheTrackersFirstDay() {
        val days = (0 until 130).map { i ->
            DayFacts(day(i), (i % 4) * 0.25, null, if (i in 100..114) mapOf(1L to TrackerDayFact(1.0, null)) else emptyMap())
        }
        val row = trackerRow(buildRows(data(days, listOf(tracker(1)), mapOf(1L to day(100))), Metric.MOOD, Span.YEAR), 1)
        assertEquals(15, row.withDays)
        assertEquals(15, row.withoutDays)
    }

    @Test fun bareTapIsNotAValueDay() {
        val days = (0 until 50).map { i ->
            val fact = if (i < 40) TrackerDayFact(if (i % 2 == 0) 6.0 else 8.0, if (i % 2 == 0) 6.0 else 8.0) else TrackerDayFact(1.0, null)
            DayFacts(day(i), (i % 3) * 0.5 - 0.5, null, mapOf(1L to fact))
        }
        val row = trackerRow(buildRows(data(days, listOf(tracker(1, TrackerKind.VALUE))), Metric.MOOD, Span.YEAR), 1)
        assertEquals(8.0, (row.subject as RowSubject.Tracker).atLeast)
        assertEquals(40, row.withDays + row.withoutDays)
    }

    @Test fun mostEvenThresholdPicksTheBalancedSplit() {
        assertEquals(7.0, mostEvenThreshold(listOf(5.0, 6.0, 6.0, 7.0, 7.0, 7.0, 8.0, 8.0)))
        assertEquals(2.0, mostEvenThreshold(listOf(1.0, 2.0, 3.0)))
        assertNull(mostEvenThreshold(listOf(4.0, 4.0, 4.0)))
    }

    @Test fun weekdaysHiddenIn90Days() {
        val days = (0 until 120).map { i -> DayFacts(day(i), (i % 5) * 0.25 - 0.5, null, emptyMap()) }
        val short = buildRows(data(days, emptyList()), Metric.MOOD, Span.D90)
        assertTrue(short.weekdaysHidden)
        assertTrue((all(short).map { it.subject } + short.thin.map { it.subject }).none { it is RowSubject.Weekday })
        val year = buildRows(data(days, emptyList()), Metric.MOOD, Span.YEAR)
        assertTrue(!year.weekdaysHidden)
        assertEquals(7, all(year).count { it.subject is RowSubject.Weekday })
    }

    @Test fun aWeakRowAmongManyFallsToUnclear() {
        val cycle = listOf(-0.375, -0.125, 0.125, 0.375)
        val days = (0 until 80).map { i ->
            val k = i / 2
            val weak = i % 2 == 0
            val facts = buildMap {
                if (weak) put(1L, TrackerDayFact(1.0, null))
                if (k % 8 < 4) for (id in 2L..10L) put(id, TrackerDayFact(1.0, null))
            }
            DayFacts(day(i), cycle[k % 4] + if (weak) 0.14 else 0.0, null, facts)
        }
        val weakAlone = welch(days.filter { 1L in it.trackers }.map { it.mood!! / 0.5 }, days.filter { 1L !in it.trackers }.map { it.mood!! / 0.5 })!!
        assertTrue(weakAlone.p in 0.01..0.05, "p = ${weakAlone.p}")
        val rows = buildRows(data(days, (1L..10L).map { tracker(it) }), Metric.MOOD, Span.D90)
        assertTrue(rows.better.isEmpty() && rows.worse.isEmpty())
        assertEquals(10, rows.unclear.size)
    }

    /** One low month, and a tracker that happened to run through it: that is about one piece of evidence, not thirty (#235). */
    @Test fun oneLowStretchIsNotAClaim() {
        val days = (0 until 200).map { i ->
            val wave = sin(2 * PI * i / 66) * 0.5 + if (i % 2 == 0) 0.1 else -0.1
            DayFacts(day(i), wave, null, if (i in 100..129) mapOf(1L to TrackerDayFact(1.0, null)) else emptyMap())
        }
        val (with, without) = days.partition { 1L in it.trackers }
        assertTrue(welch(with.map { it.mood!! }, without.map { it.mood!! })!!.p < 0.001)
        val rows = buildRows(data(days, listOf(tracker(1))), Metric.MOOD, Span.D90)
        assertTrue(rows.better.isEmpty() && rows.worse.isEmpty())
        assertEquals(1, rows.unclear.size)
    }

    @Test fun energyUsesEnergyDaysAndSteps() {
        val energyDays = (0 until 40).map { i ->
            val had = i % 2 == 0
            val alt = (i / 2) % 2 == 0
            val energy = if (had) (if (alt) 1.0 else 0.5) else (if (alt) 0.0 else -0.5)
            DayFacts(day(i), 0.0, energy, if (had) mapOf(1L to TrackerDayFact(1.0, null)) else emptyMap())
        }
        val moodOnly = (40 until 70).map { i -> DayFacts(day(i), 0.5, null, mapOf(1L to TrackerDayFact(1.0, null))) }
        val row = trackerRow(buildRows(data(energyDays + moodOnly, listOf(tracker(1))), Metric.ENERGY, Span.YEAR), 1)
        assertEquals(1.0, row.estimate, 1e-9)
        assertEquals(40, row.withDays + row.withoutDays)
    }

    @Test fun noDataGivesEmptyRows() {
        val rows = buildRows(InsightsData(emptyList(), emptyList(), emptyMap(), null, emptyMap()), Metric.MOOD, Span.YEAR)
        assertTrue(rows.better.isEmpty() && rows.worse.isEmpty() && rows.unclear.isEmpty())
        assertTrue(rows.thin.all { it.subject is RowSubject.Weekday && it.have == 0 })
    }

    @Test fun allTimeIsFast() {
        val trackers = (1L..20L).map { tracker(it, if (it % 3 == 0L) TrackerKind.VALUE else TrackerKind.TOGGLE) }
        val days = (0 until 1400).map { i ->
            val facts = trackers.filter { (i * 7 + it.id * 13) % 5 < 2 }.associate { it.id to TrackerDayFact(1.0 + (i % 9), 1.0 + (i % 9)) }
            DayFacts(day(i), ((i * 37) % 9) / 4.0 - 1.0, null, facts)
        }
        val input = data(days, trackers)
        // One call first: a cold JVM spends most of the first call loading classes, not computing.
        buildRows(input, Metric.MOOD, Span.ALL)
        var rows: InsightRows? = null
        // Only buildRows inside the timer: kotlin.test's first assertIs spends about a second loading reflection.
        val took = measureTime { rows = buildRows(input, Metric.MOOD, Span.ALL) }
        assertTrue(rows!!.better.size + rows!!.worse.size + rows!!.unclear.size > 0)
        assertTrue(took.inWholeMilliseconds < 1000, "took $took")
    }

    /** CR #114: a row that met the minimum but has no variation still counts in the correction, as p = 1. */
    @Test fun anUntestableRowStillCountsInTheCorrection() {
        // Days 0..19 have mood 0.5, days 20..39 mood 0. A: ten of the first and four of the rest. B: all of the first.
        val days = (0 until 40).map { i ->
            val facts = buildMap {
                if (i < 10 || i in 20..23) put(1L, TrackerDayFact(1.0, null))
                if (i < 20) put(2L, TrackerDayFact(1.0, null))
            }
            DayFacts(day(i), if (i < 20) 0.5 else 0.0, null, facts)
        }
        val aAlone = welch(days.filter { 1L in it.trackers }.map { it.mood!! / 0.5 }, days.filter { 1L !in it.trackers }.map { it.mood!! / 0.5 })!!
        assertTrue(aAlone.p in 0.025..0.05, "p = ${aAlone.p}")
        assertNull(welch(days.filter { 2L in it.trackers }.map { it.mood!! / 0.5 }, days.filter { 2L !in it.trackers }.map { it.mood!! / 0.5 }))
        val rows = buildRows(data(days, listOf(tracker(1), tracker(2))), Metric.MOOD, Span.D90)
        assertTrue(rows.better.isEmpty() && rows.worse.isEmpty())
        assertEquals(setOf(1L, 2L), rows.unclear.map { (it.subject as RowSubject.Tracker).tracker.id }.toSet())
    }

    /** CR #114: the lowest rounded value is a threshold too when raw values fall on both sides of it. */
    @Test fun theLowestRoundedValueCanSplit() {
        val values = List(14) { 1.96 } + List(14) { 2.04 } + 3.0
        assertEquals(2.0, mostEvenThreshold(values))
    }
}
