package com.lattice.features.insights

import com.lattice.core.data.insights.InsightRow
import com.lattice.core.data.insights.InsightRows
import com.lattice.core.data.insights.RowSubject
import com.lattice.core.data.insights.ThinRow
import kotlinx.datetime.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals

class WeekdayStripTest {
    private fun day(d: DayOfWeek, estimate: Double) = InsightRow(RowSubject.Weekday(d), 50, 300, estimate, estimate - 0.2, estimate + 0.2)

    /** Seven cells, Monday first: a number only for a day that holds up, whichever list it came from. */
    @Test fun everyWeekdayGetsOneCellInOrder() {
        val rows = InsightRows(
            better = listOf(day(DayOfWeek.SATURDAY, 0.4)),
            worse = listOf(day(DayOfWeek.MONDAY, -0.3)),
            unclear = listOf(day(DayOfWeek.TUESDAY, 0.1)),
            thin = listOf(ThinRow(RowSubject.Weekday(DayOfWeek.SUNDAY), 9)),
            weekdaysHidden = false,
        )
        val cells = weekdayCells(rows)
        assertEquals(DayOfWeek.entries, cells.map { it.day })
        assertEquals(WeekdayResult.Holds(day(DayOfWeek.MONDAY, -0.3), better = false), cells[0].result)
        assertEquals(WeekdayResult.Unclear, cells[1].result)
        assertEquals(WeekdayResult.Holds(day(DayOfWeek.SATURDAY, 0.4), better = true), cells[5].result)
        assertEquals(WeekdayResult.Thin, cells[6].result)
        assertEquals(WeekdayResult.Thin, cells[2].result) // untested (absent) reads as not enough days
    }
}
