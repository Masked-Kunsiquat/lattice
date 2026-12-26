package com.lattice.core.data.insights

import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class CompareDaysTest {
    private val start = LocalDate(2026, 1, 1)
    private val random = Random(235)

    private fun gaussian() = (1..12).sumOf { random.nextDouble() } - 6

    /** Invented moods of which [r] carries over to the next day. */
    private fun moods(days: Int, r: Double): List<DayValue> {
        var mood = gaussian()
        return List(days) { i ->
            if (i > 0) mood = r * mood + sqrt(1 - r * r) * gaussian()
            DayValue(start.plus(DatePeriod(days = i)), mood)
        }
    }

    /** On for 40% of the days; [streak] is how much being on carries over. It knows nothing of the moods. */
    private fun tracker(days: Int, streak: Double): List<Boolean> {
        var on = random.nextDouble() < 0.4
        return List(days) { i ->
            if (i > 0) on = random.nextDouble() < 0.4 * (1 - streak) + (if (on) streak else 0.0)
            on
        }
    }

    private class Claims(val today: Double, val before: Double)

    /** The share of invented years in which the tracker holds up, with [compareDays] and with plain [welch]. */
    private fun claims(r: Double, streak: Double, effect: Double = 0.0, written: (Int) -> Boolean = { true }): Claims {
        var now = 0
        var before = 0
        var runs = 0
        while (runs < RUNS) {
            val on = tracker(365, streak)
            val days = moods(365, r).mapIndexed { i, d -> if (on[i]) d.copy(value = d.value + effect) else d }
            val (with, without) = days.withIndex().filter { written(it.index) }.partition { on[it.index] }
            if (minOf(with.size, without.size) < MIN_DAYS) continue
            runs++
            if (compareDays(with.map { it.value }, without.map { it.value })!!.p < 0.05) now++
            if (welch(with.map { it.value.value }, without.map { it.value.value })!!.p < 0.05) before++
        }
        return Claims(now.toDouble() / RUNS, before.toDouble() / RUNS)
    }

    @Test fun aStreakyTrackerThatMeansNothingRarelyHoldsUp() {
        val claims = claims(r = 0.5, streak = 0.8)
        assertTrue(claims.before > 0.12, "the plain test claimed ${claims.before}, so this no longer tests anything")
        assertTrue(claims.today < 0.09, "claimed ${claims.today}")
    }

    @Test fun norWhenOnlyEveryOtherDayIsWritten() {
        val claims = claims(r = 0.7, streak = 0.9, written = { it % 2 == 0 })
        assertTrue(claims.before > 0.12, "${claims.before}")
        assertTrue(claims.today < 0.09, "claimed ${claims.today}")
    }

    @Test fun aRealDifferenceIsStillFound() {
        assertTrue(claims(r = 0.5, streak = 0.8, effect = 0.5).today > 0.75)
        assertTrue(claims(r = 0.0, streak = 0.8, effect = 0.5).today > 0.95)
    }

    /** A Monday's neighbors are on the other side, so what carries over is no reason to doubt it. */
    @Test fun weekdaysStayAsTheyWere() {
        val (mondays, rest) = moods(365, r = 0.5).partition { it.date.dayOfWeek == DayOfWeek.MONDAY }
        assertEquals(welch(mondays.map { it.value }, rest.map { it.value }), compareDays(mondays, rest))
    }

    @Test fun theRangeWidensAroundTheSameDifference() {
        val (first, second) = moods(200, r = 0.6).withIndex().partition { it.index < 100 }
        val with = first.map { it.value }
        val without = second.map { it.value }
        val plain = welch(with.map { it.value }, without.map { it.value })!!
        val days = compareDays(with, without)!!
        assertEquals(plain.estimate, days.estimate)
        assertTrue(days.low < plain.low && days.high > plain.high && days.p > plain.p, "$plain $days")
        assertEquals(days.p < 0.05, days.low > 0 || days.high < 0)
    }

    @Test fun whatCarriesOverIsReadFromTheDays() {
        for (r in listOf(0.0, 0.3, 0.7)) {
            val residuals = moods(3000, r)
            assertEquals(r, carryOver(residuals), 0.07)
            // Only days two apart are left, which share r squared.
            assertEquals(r * r, carryOver(residuals.filterIndexed { i, _ -> i % 2 == 0 }).let { it * it }, 0.07)
        }
    }

    /** A backup may hold any date: one thousands of years off must cost no more than any other day. */
    @Test fun aDateFarAwayIsOnlyOneMoreDay() {
        val days = moods(60, r = 0.3)
        val far = days.take(29) + DayValue(LocalDate(999_999, 1, 1), 0.2)
        assertTrue(compareDays(far, days.drop(30) + DayValue(LocalDate(-999_999, 1, 1), 0.1))!!.p in 0.0..1.0)
    }

    @Test fun nothingToCompareIsNull() {
        val days = moods(30, r = 0.0)
        assertNull(compareDays(days, emptyList()))
        assertNull(compareDays(days.take(15).map { it.copy(value = 0.5) }, days.drop(15).map { it.copy(value = 0.5) }))
    }

    private companion object {
        const val RUNS = 400
    }
}
