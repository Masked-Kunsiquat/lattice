package com.lattice.core.data.insights

import com.lattice.core.data.mood.Face
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

class CalendarTrendTest {
    private fun data(days: List<DayFacts>) = InsightsData(days, emptyList(), emptyMap(), null, emptyMap())
    private fun d(iso: String, mood: Double?) = DayFacts(LocalDate.parse(iso), mood, null, emptyMap())

    @Test fun calendarUsesNearestFace() {
        val cal = calendarYear(data(listOf(d("2026-03-01", 0.3), d("2026-03-02", -0.8), d("2026-03-03", null), d("2025-12-31", 1.0))), 2026)
        assertEquals(mapOf(LocalDate(2026, 3, 1) to Face.GOOD, LocalDate(2026, 3, 2) to Face.AWFUL), cal)
    }

    @Test fun aCalendarTieGoesToTheLastMood() {
        val day = LocalDate(2026, 3, 1)
        val cal = calendarYear(data(listOf(DayFacts(day, mood = 0.75, energy = null, trackers = emptyMap(), lastMood = 1.0))), 2026)
        assertEquals(Face.GREAT, cal[day])
    }

    @Test fun trendIs13WeeksFor90Days() {
        val today = LocalDate(2026, 12, 16)
        val days = (0 until 91).map { DayFacts(today.minus(DatePeriod(days = it)), 0.5, null, emptyMap()) }
        val points = trend(data(days), Span.D90, today)
        assertEquals(13, points.size)
        assertEquals(today.minus(DatePeriod(days = 6)), points.last().start)
        assertEquals(today.minus(DatePeriod(days = 90)), points.first().start)
        assertEquals(0.5, points.last().mean!!, 1e-12)
    }

    @Test fun trendMonthWithoutMoodIsAGap() {
        val today = LocalDate(2026, 12, 16)
        val points = trend(data(listOf(d("2026-10-05", 0.5), d("2026-12-01", 0.0))), Span.YEAR, today)
        assertEquals(LocalDate(2025, 12, 1), points.first().start)
        assertEquals(LocalDate(2026, 12, 1), points.last().start)
        val november = points.single { it.start == LocalDate(2026, 11, 1) }
        assertNull(november.mean)
        assertNull(november.p25)
        assertNull(november.p75)
    }

    @Test fun trendQuartiles() {
        val days = (1..8).map { d("2026-06-" + it.toString().padStart(2, '0'), it * 0.1) }
        val june = trend(data(days), Span.ALL, LocalDate(2026, 6, 30)).single()
        assertEquals(LocalDate(2026, 6, 1), june.start)
        assertEquals(0.45, june.mean!!, 1e-12)
        assertEquals(0.275, june.p25!!, 1e-12)
        assertEquals(0.625, june.p75!!, 1e-12)
    }

    /** CR #114: a span ends today, so a mood dated later never joins the current month. */
    @Test fun trendStopsAtToday() {
        val today = LocalDate(2026, 12, 16)
        val days = listOf(d("2026-12-16", 0.0), d("2026-12-20", 1.0))
        for (span in listOf(Span.YEAR, Span.ALL)) {
            val december = trend(data(days), span, today).last()
            assertEquals(LocalDate(2026, 12, 1), december.start, span.name)
            assertEquals(0.0, december.mean!!, 1e-12, span.name)
            assertEquals(0.0, december.p75!!, 1e-12, span.name)
        }
    }
}
