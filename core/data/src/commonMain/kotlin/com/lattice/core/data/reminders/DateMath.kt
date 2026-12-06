package com.lattice.core.data.reminders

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
     * Returns null when the date is valid, else a user-facing message. This is the one rule set:
     * the repository and the backup codec both use it, and [nextOccurrence] never throws for a
     * date it accepts.
     */
    fun dateProblem(month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?): String? = when {
        month !in 1..12 -> "The month must be between 1 and 12."
        day < 1 || day > daysInMonth(month, year) -> "That day doesn't exist in that month."
        year != null && year !in YEARS -> "That year isn't valid."
        !repeatsYearly && year == null -> "A date that doesn't repeat needs a year."
        headsUpDays != null && headsUpDays !in 0..30 -> "The heads-up must be between 0 and 30 days."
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
