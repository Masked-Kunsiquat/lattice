package com.lattice.features.people

import com.lattice.core.data.model.PersonDate
import com.lattice.core.data.model.PersonDateView
import com.lattice.core.data.repository.StayInTouchView
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class FormattingTest {
    private fun view(label: String, year: Int?, next: LocalDate?, days: Int?, turns: Int?, yearly: Boolean = true) =
        PersonDateView(PersonDate(1, 1, label, 3, 14, year, yearly, null), next, days, turns)

    @Test fun birthdayInDaysAndTurns() {
        assertEquals(
            "\uD83C\uDF82 Birthday · Mar 14 (in 99 days) · turns 37",
            formatDateRow(view("Birthday", 1990, LocalDate(2027, 3, 14), 99, 37)),
        )
    }

    @Test fun todayAndNoYear() {
        assertEquals("\uD83C\uDF82 birthday · Mar 14 (today)", formatDateRow(view("birthday", null, LocalDate(2027, 3, 14), 0, null)))
    }

    @Test fun otherDatesCountYears() {
        assertEquals("Anniversary · Mar 14 (in 1 day) · 1 year", formatDateRow(view("Anniversary", 2026, LocalDate(2027, 3, 14), 1, 1)))
        assertEquals("Anniversary · Mar 14 (in 1 day) · 5 years", formatDateRow(view("Anniversary", 2022, LocalDate(2027, 3, 14), 1, 5)))
    }

    @Test fun pastOnceDateShowsItsDate() {
        assertEquals("Move · Mar 14, 2020", formatDateRow(view("Move", 2020, null, null, null, yearly = false)))
    }

    @Test fun stayInTouchLine() {
        assertEquals("Stay in touch: off", formatStayInTouch(null))
        assertEquals(
            "Stay in touch: every 3 weeks · last with Nov 28",
            formatStayInTouch(StayInTouchView(3, LocalDate(2026, 11, 28), LocalDate(2026, 12, 19), false)),
        )
        assertEquals("Stay in touch: every week", formatStayInTouch(StayInTouchView(1, null, LocalDate(2026, 12, 11), false)))
    }
}
