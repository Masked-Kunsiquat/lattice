package com.lattice.features.journal.entry

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class FormattingTest {
    @Test fun entryDateLeavesOutThisYear() {
        assertEquals("Fri 4 Dec", formatEntryDate(LocalDate(2026, 12, 4), today = LocalDate(2026, 12, 22)))
    }

    @Test fun entryDateShowsAnotherYear() {
        assertEquals("Thu 4 Dec 2025", formatEntryDate(LocalDate(2025, 12, 4), today = LocalDate(2026, 1, 2)))
    }
}
