package com.lattice.features.people.today

import com.lattice.core.data.reminders.DateItem
import com.lattice.core.data.reminders.TodayItem
import com.lattice.core.data.reminders.TouchItem
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

/** The daily notification's lines. */
class DigestTextTest {
    private val locale = Locale.getDefault()

    @BeforeTest fun english() = Locale.setDefault(Locale.US)

    @AfterTest fun restore() = Locale.setDefault(locale)

    private fun line(item: TodayItem) = runBlocking { digestLine(item, today = LocalDate(2026, 12, 6)) }

    private fun date(label: String, daysUntil: Int, turns: Int? = null, ideas: List<String> = emptyList()) =
        DateItem(1, 1, "Sam", label, LocalDate(2026, 12, 5), daysUntil, turns, ideas)

    @Test fun aBirthdayHasItsAgeAndGiftIdeas() {
        assertEquals("🎂 Sam's birthday in 3 days · turns 37 · ideas: cookbook, tea", line(date("Birthday", 3, 37, listOf("cookbook", "tea"))))
        assertEquals("🎂 Sam's birthday today · turns 1", line(date("Birthday", 0, 1)))
    }

    /** A snoozed date that has passed names its day. */
    @Test fun aPastDateReadsAsItsDay() = assertEquals("🎂 Sam's birthday on Dec 5 · turns 38", line(date("Birthday", -1, 38)))

    @Test fun otherDatesCountYearsAndKeepTheirOwnCase() {
        assertEquals("Sam's Wedding anniversary today · 5 years", line(date("Wedding anniversary", 0, 5)))
        assertEquals("Sam's anniversary in 1 day · 1 year", line(date(" Anniversary ", 1, 1)))
        assertEquals("Sam's Diwali in 3 days", line(date("Diwali", 3)))
    }

    @Test fun stayingInTouchSaysHowOftenAndWhenLast() {
        val touch = TouchItem(1, "Sam", 3, LocalDate(2026, 11, 28), LocalDate(2026, 12, 19), "Started a new job")
        assertEquals("Sam · every 3 weeks · last with Nov 28 · Started a new job", line(touch))
        assertEquals("Sam · every week", line(TouchItem(1, "Sam", 1, null, LocalDate(2026, 12, 19), null)))
    }
}
