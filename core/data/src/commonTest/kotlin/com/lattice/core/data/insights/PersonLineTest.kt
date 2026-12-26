package com.lattice.core.data.insights

import kotlin.math.PI
import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class PersonLineTest {
    private val start = LocalDate(2026, 1, 1)
    private fun day(i: Int) = start.plus(DatePeriod(days = i))
    private val sam = 7L

    /** [n] days; [with] picks the days Sam was there; [mood] gives each day's mood. */
    private fun data(n: Int, with: (Int) -> Boolean, mood: (Int) -> Double?): InsightsData {
        val days = (0 until n).map { DayFacts(day(it), mood(it), null, emptyMap()) }
        val withDays = (0 until n).filter(with).map(::day).toSet()
        return InsightsData(days, emptyList(), emptyMap(), withDays.minOrNull(), if (withDays.isEmpty()) emptyMap() else mapOf(sam to withDays))
    }

    @Test fun personNeverWithIsNone() {
        assertEquals(PersonLine.None, personLine(data(40, { false }, { 0.0 }), sam))
    }

    @Test fun personThinUnclearAndHolds() {
        assertEquals(PersonLine.Thin(9), personLine(data(40, { it < 9 }, { (it % 3) * 0.5 }), sam))

        val cycle = listOf(-0.5, 0.0, 0.5, 1.0)
        val unclear = personLine(data(40, { it % 2 == 0 }, { cycle[(it / 2) % 4] }), sam)
        assertEquals(PersonLine.Unclear(20), unclear)

        val holds = personLine(
            data(40, { it % 2 == 0 }, { i ->
                if (i % 2 ==
                    0
                ) {
                    (if ((i / 2) % 2 == 0) 0.5 else 1.0)
                } else {
                    (if ((i / 2) % 2 == 0) -0.5 else 0.0)
                }
            }),
            sam,
        )
        assertIs<PersonLine.Holds>(holds)
        assertEquals(20, holds.withDays)
        assertEquals(2.0, holds.estimate, 1e-9)
        assertEquals(true, holds.low > 0)
    }

    /** One visit during a good stretch: the days of it say one thing, not twenty (#235). */
    @Test fun oneLongVisitIsUnclear() {
        val line = personLine(data(200, { it in 0..19 || it == 199 }, { i -> cos(2 * PI * i / 66) * 0.5 + if (i % 2 == 0) 0.1 else -0.1 }), sam)
        assertEquals(PersonLine.Unclear(21), line)
    }

    @Test fun personIgnoresDaysBeforeFirstContact() {
        // 30 low days before Sam ever appears, then 40 days alternating; the early days must not count as "without".
        val line = personLine(
            data(70, { it >= 30 && it % 2 == 0 }, { i -> if (i < 30) -1.0 else listOf(-0.5, 0.0, 0.5, 1.0)[(i / 2) % 4] }),
            sam,
        )
        assertEquals(PersonLine.Unclear(20), line)
    }
}
