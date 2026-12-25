package com.lattice.features.journal.timeline

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.model.TimelineItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

/** The flipped timeline's pure parts (#129): heading dates, strip weeks and where a strip tap goes. */
class TimelineDaysTest {
    private val today = LocalDate(2026, 12, 16)

    @Test fun headingDatesDropTheYearOnlyThisYear() {
        assertEquals("Tue 15 Dec", headingDate(LocalDate(2026, 12, 15), today))
        assertEquals("Mon 15 Dec 2025", headingDate(LocalDate(2025, 12, 15), today))
    }

    @Test fun weekPagesEndToday() {
        assertEquals((10..16).map { LocalDate(2026, 12, it) }, weekOf(0, today))
        assertEquals((3..9).map { LocalDate(2026, 12, it) }, weekOf(1, today))
    }

    @Test fun pagesReachTheFirstEntrysWeek() {
        assertEquals(1, weekCount(null, today))
        assertEquals(1, weekCount(LocalDate(2026, 12, 10), today))
        assertEquals(2, weekCount(LocalDate(2026, 12, 9), today))
    }

    private fun item(id: Long, date: LocalDate) =
        TimelineItem(id, EntryKind.ENTRY, Instant.parse("2026-12-01T12:00:00Z"), date, null, "x", emptyList(), emptyList(), emptyList())

    @Test fun aTapScrollsToThatDayOrTheNearestEarlier() {
        // Newest first; in the flipped list each day is its rows then its heading.
        val days = listOf(
            DaySection(LocalDate(2026, 12, 16), null, listOf(item(1, LocalDate(2026, 12, 16)), item(2, LocalDate(2026, 12, 16)))),
            DaySection(LocalDate(2026, 12, 14), null, listOf(item(3, LocalDate(2026, 12, 14)))),
            DaySection(LocalDate(2026, 12, 10), null, listOf(item(4, LocalDate(2026, 12, 10)))),
        )
        assertEquals(2, listIndexOf(LocalDate(2026, 12, 16), days))
        assertEquals(4, listIndexOf(LocalDate(2026, 12, 14), days))
        // The 12th has nothing: the nearest earlier day with entries is the 10th.
        assertEquals(6, listIndexOf(LocalDate(2026, 12, 12), days))
        assertNull(listIndexOf(LocalDate(2026, 12, 9), days))
    }
}
