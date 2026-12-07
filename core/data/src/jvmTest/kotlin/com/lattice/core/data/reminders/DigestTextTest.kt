package com.lattice.core.data.reminders

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DigestTextTest {
    private fun birthday(daysUntil: Int, turns: Int? = null, ideas: List<String> = emptyList()) =
        DateItem(1, 1, "Sam", "Birthday", LocalDate(2027, 3, 14), daysUntil, turns, ideas)

    private val touch = TouchItem(1, "Sam", 3, LocalDate(2026, 11, 28), LocalDate(2026, 12, 19), "Started a new job")

    @Test fun oneItemLineIsTheTitle() {
        val n = DigestText.build(listOf(touch))
        assertEquals("Sam · every 3 weeks · last with Nov 28 · Started a new job", n.title)
        assertEquals(listOf(n.title), n.lines)
    }

    @Test fun manyItemsCountInTitle() {
        val n = DigestText.build(listOf(touch, birthday(0)))
        assertEquals("2 reminders", n.title)
        assertEquals(2, n.lines.size)
        assertEquals("🎂 Sam's birthday today", n.lines[1])
    }

    @Test fun birthdayLineWithTurnsAndIdeas() {
        assertEquals(
            "🎂 Sam's birthday in 3 days · turns 37 · ideas: cookbook",
            DigestText.build(listOf(birthday(3, 37, listOf("cookbook")))).title,
        )
    }

    @Test fun anniversaryReadsYearsNotTurns() {
        val anniversary = DateItem(2, 1, "Sam", "Wedding anniversary", LocalDate(2026, 12, 5), 0, 5, emptyList())
        assertEquals("Sam's Wedding anniversary today · 5 years", DigestText.line(anniversary))
    }

    @Test fun oneYearIsSingular() {
        val anniversary = DateItem(2, 1, "Sam", "Wedding anniversary", LocalDate(2026, 12, 5), 0, 1, emptyList())
        assertEquals("Sam's Wedding anniversary today · 1 year", DigestText.line(anniversary))
        assertEquals("🎂 Sam's birthday today · turns 1", DigestText.line(birthday(0, 1)))
    }

    @Test fun snoozedPastOccurrenceReadsAsItsDay() {
        val past = DateItem(1, 1, "Sam", "Birthday", LocalDate(2026, 12, 5), -1, 38, listOf("cookbook"))
        assertEquals("🎂 Sam's birthday on Dec 5 · turns 38 · ideas: cookbook", DigestText.line(past))
    }

    @Test fun typedLabelsKeepTheirCase() {
        val diwali = DateItem(1, 1, "Sam", "Diwali", LocalDate(2027, 11, 8), 3, null, emptyList())
        assertEquals("Sam's Diwali in 3 days", DigestText.line(diwali))
        val anniversary = DateItem(1, 1, "Sam", " Anniversary ", LocalDate(2027, 11, 8), 1, 2, emptyList())
        assertEquals("Sam's anniversary in 1 day · 2 years", DigestText.line(anniversary))
    }

    @Test fun touchWithoutContactOrOpener() {
        val t = TouchItem(1, "Sam", 1, null, LocalDate(2026, 12, 19), null)
        assertEquals("Sam · every week", DigestText.build(listOf(t)).title)
    }
}
