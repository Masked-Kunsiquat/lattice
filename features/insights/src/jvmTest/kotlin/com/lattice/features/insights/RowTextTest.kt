package com.lattice.features.insights

import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.insights.InsightRow
import com.lattice.core.data.insights.RowSubject
import com.lattice.core.data.search.DateRange
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.TrackerCondition
import com.lattice.core.data.search.TrackerTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RowTextTest {
    private val from = LocalDate(2026, 1, 1)
    private val to = LocalDate(2026, 12, 17)
    private val exercise = TrackerEntity(id = 3, tag = "exercise", label = "exercise", emoji = "🏃", kind = TrackerKind.TOGGLE, onBoard = true, boardOrder = 0)
    private val sleep = TrackerEntity(id = 4, tag = "sleep", label = "sleep", emoji = "😴", kind = TrackerKind.VALUE, unit = "h", onBoard = true, boardOrder = 1)

    private fun row(subject: RowSubject) = InsightRow(subject, withDays = 118, withoutDays = 232, estimate = 0.6, low = 0.3, high = 0.9)

    @Test fun signedTenthsKeepsTheSign() {
        assertEquals("+0.6", signedTenths(0.6))
        assertEquals("\u22120.3", signedTenths(-0.3))
        assertEquals("+0.0", signedTenths(0.04))
        assertEquals("\u22120.0", signedTenths(-0.04))
        assertEquals("+0.3", signedTenths(0.25))
        assertEquals("\u22120.3", signedTenths(-0.25))
        assertEquals("0.0", signedTenths(0.0))
        assertEquals("+1.0", signedTenths(1.0))
    }

    @Test fun plainTenthsDropsAZero() {
        assertEquals("7", plainTenths(7.0))
        assertEquals("7.5", plainTenths(7.5))
        assertEquals("7.5", plainTenths(7.46))
    }

    @Test fun rangeFractionClamps() {
        assertEquals(0f, rangeFraction(-1.5))
        assertEquals(0.5f, rangeFraction(0.0))
        assertEquals(1f, rangeFraction(1.5))
        assertEquals(1f, rangeFraction(3.0))
        assertEquals(0f, rangeFraction(-9.0))
    }

    @Test fun aToggleRowSearchesHad() {
        assertEquals(
            SearchFilter(trackers = listOf(TrackerCondition(3, TrackerTest.Had)), dates = DateRange(from, to)),
            row(RowSubject.Tracker(exercise, null)).searchFilter(from, to),
        )
    }

    @Test fun aValueRowSearchesAtLeastItsThreshold() {
        assertEquals(
            SearchFilter(trackers = listOf(TrackerCondition(4, TrackerTest.AtLeast(7.0))), dates = DateRange(from, to)),
            row(RowSubject.Tracker(sleep, 7.0)).searchFilter(from, to),
        )
    }

    @Test fun aWeekdayRowHasNoSearch() {
        assertNull(row(RowSubject.Weekday(DayOfWeek.MONDAY)).searchFilter(from, to))
    }
}
