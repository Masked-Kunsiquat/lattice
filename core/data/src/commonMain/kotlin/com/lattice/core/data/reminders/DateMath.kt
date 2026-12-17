package com.lattice.core.data.reminders

import com.lattice.core.data.util.InputProblem
import kotlinx.datetime.LocalDate

/** Pure date rules for people's dates. No clock reads: callers pass `today`. */
object DateMath {
    /** The years a date may carry; keeps every `LocalDate` built from a validated date in range. */
    val YEARS: IntRange = 1..9999

    fun isLeapYear(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

    /** The days in [month] of [year]; a null [year] counts February as 29 (a yearly Feb 29 is allowed). */
    fun daysInMonth(month: Int, year: Int?): Int = when (month) {
        2 -> if (year == null || isLeapYear(year)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /**
     * Returns null when the date is valid, else why not. This is the one rule set:
     * the repository and the backup codec both use it, and [nextOccurrence] never throws for a
     * date it accepts.
     */
    fun dateProblem(month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?): InputProblem? = when {
        month !in 1..12 -> InputProblem.MONTH_RANGE
        day < 1 || day > daysInMonth(month, year) -> InputProblem.DAY_NOT_IN_MONTH
        year != null && year !in YEARS -> InputProblem.YEAR_INVALID
        !repeatsYearly && year == null -> InputProblem.DATE_NEEDS_YEAR
        headsUpDays != null && headsUpDays !in 0..30 -> InputProblem.HEADS_UP_RANGE
        else -> null
    }

    /**
     * The next date on or after [today] this date falls on, or null for a once-date in the past.
     * A yearly Feb 29 lands on Feb 28 in a non-leap year. For an invalid date it returns null
     * instead of throwing.
     */
    fun nextOccurrence(month: Int, day: Int, year: Int?, repeatsYearly: Boolean, today: LocalDate): LocalDate? {
        if (dateProblem(month, day, year, repeatsYearly, null) != null) return null
        if (!repeatsYearly) {
            val once = LocalDate(year ?: return null, month, day)
            return once.takeIf { it >= today }
        }
        val first = maxOf(today.year, year ?: today.year)
        for (y in first..first + 1) {
            val d = if (month == 2 && day == 29 && !isLeapYear(y)) 28 else day
            val candidate = LocalDate(y, month, d)
            if (candidate >= today) return candidate
        }
        return null
    }

    fun isBirthday(label: String): Boolean = label.trim().equals("birthday", ignoreCase = true)

    fun defaultHeadsUp(label: String): Int = if (isBirthday(label)) 3 else 0
}
