package com.lattice.features.people

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

@OptIn(ExperimentalTestApi::class)
class LastWithTest {
    private val today = LocalDate(2026, 12, 4)

    private fun ago(days: Int) = today.minus(DatePeriod(days = days))

    /** "Last with" in words: days, then weeks, then months, then the date past a year (#129). */
    @Test fun lastWithReadsAsAnAge() = runComposeUiTest {
        val shown = mutableListOf<String>()
        setContent {
            listOf(today, ago(1), ago(3), ago(13), ago(14), ago(59), ago(60), ago(364), ago(365), null, today.plusDays(2))
                .forEach { shown += formatLastWith(it, today) }
        }
        waitForIdle()
        assertEquals(
            listOf(
                "Today", "Yesterday", "3 days ago", "13 days ago", "2 weeks ago", "8 weeks ago",
                "2 months ago", "12 months ago", "Dec 4, 2025", "Never", "Today",
            ),
            shown,
        )
    }

    private fun LocalDate.plusDays(n: Int) = this.minus(DatePeriod(days = -n))
}
