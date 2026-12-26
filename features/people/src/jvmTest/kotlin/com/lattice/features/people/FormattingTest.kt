package com.lattice.features.people

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.model.PersonDate
import com.lattice.core.data.model.PersonDateView
import com.lattice.core.data.repository.StayInTouchView
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

/** The person page's rows, read from the string resources as the screen reads them. */
@OptIn(ExperimentalTestApi::class)
private val TODAY = LocalDate(2026, 12, 5)

class FormattingTest {
    private fun text(content: @Composable () -> String): String {
        var out = ""
        runComposeUiTest {
            setContent { out = content() }
            waitForIdle()
        }
        return out
    }

    private fun view(label: String, year: Int?, next: LocalDate?, days: Int?, turns: Int?, yearly: Boolean = true) =
        PersonDateView(PersonDate(1, 1, label, 3, 14, year, yearly, null), next, days, turns)

    @Test fun birthdayInDaysAndTurns() {
        assertEquals(
            "\uD83C\uDF82 Birthday · Mar 14 (in 99 days) · turns 37",
            text { formatDateRow(view("Birthday", 1990, LocalDate(2027, 3, 14), 99, 37), TODAY) },
        )
    }

    @Test fun todayAndNoYear() {
        assertEquals("\uD83C\uDF82 birthday · Mar 14 (today)", text { formatDateRow(view("birthday", null, LocalDate(2027, 3, 14), 0, null), TODAY) })
    }

    @Test fun otherDatesCountYears() {
        assertEquals("Anniversary · Mar 14 (in 1 day) · 1 year", text { formatDateRow(view("Anniversary", 2026, LocalDate(2027, 3, 14), 1, 1), TODAY) })
        assertEquals("Anniversary · Mar 14 (in 1 day) · 5 years", text { formatDateRow(view("Anniversary", 2022, LocalDate(2027, 3, 14), 1, 5), TODAY) })
    }

    @Test fun pastOnceDateShowsItsDate() {
        assertEquals("Move · Mar 14, 2020", text { formatDateRow(view("Move", 2020, null, null, null, yearly = false), TODAY) })
    }

    @Test fun daysUntil() {
        assertEquals("(today)", text { formatDaysUntil(0) })
        assertEquals("(in 1 day)", text { formatDaysUntil(1) })
        assertEquals("(in 12 days)", text { formatDaysUntil(12) })
    }

    @Test fun giftRow() {
        assertEquals(
            "Idea · That cookbook · Birthday",
            text {
                formatGiftRow(com.lattice.core.data.model.Gift(1, 1, "That cookbook", "Birthday", GiftStatus.IDEA, null, null), TODAY)
            },
        )
    }

    /** A date in another year says so: every 52 weeks, "next by" may be almost a year away (#129 review). */
    @Test fun nextByNamesTheYearWhenItIsNotThisYear() {
        assertEquals(
            "Stay in touch: every 52 weeks · next by Dec 17, 2027",
            text { formatStayInTouch(TODAY_FOR_TOUCH, StayInTouchView(52, LocalDate(2026, 12, 17), LocalDate(2027, 12, 17), false)) },
        )
    }

    /** The card says what comes next: the date it falls due, or that it is due now (#129). */
    @Test fun stayInTouchLine() {
        assertEquals(
            "Stay in touch: every 3 weeks · next by Dec 19",
            text { formatStayInTouch(TODAY_FOR_TOUCH, StayInTouchView(3, LocalDate(2026, 11, 28), LocalDate(2026, 12, 19), false)) },
        )
        assertEquals(
            "Stay in touch: every week · due now",
            text {
                formatStayInTouch(TODAY_FOR_TOUCH, StayInTouchView(1, null, LocalDate(2026, 12, 11), true))
            },
        )
    }

    /** Russian counts 21 as "one": the line must still say 21, never "every week" (#112 review). With no Russian
     *  text yet, the English "one" form is used, so it reads "21 week". */
    @Test fun stayInTouchKeepsTheNumberWhereOneIsNotOne() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("ru"))
        try {
            assertEquals(
                "Stay in touch: every 21 week · next by Dec 11",
                text {
                    formatStayInTouch(TODAY_FOR_TOUCH, StayInTouchView(21, null, LocalDate(2026, 12, 11), false))
                },
            )
        } finally {
            Locale.setDefault(before)
        }
    }
}

private val TODAY_FOR_TOUCH = LocalDate(2026, 12, 4)
