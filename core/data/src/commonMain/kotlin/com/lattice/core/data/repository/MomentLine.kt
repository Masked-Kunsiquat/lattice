package com.lattice.core.data.repository

/**
 * The save moment's one true line (#125), first match wins: a gap of [MIN_GAP_DAYS] or more days
 * before the entry, then a tracker tapped in it that has run [MIN_RUN_DAYS] or more days up to its
 * date, then the count of entries in its week (Monday to its date). Never a missed day or a debt.
 */
sealed interface MomentLine {
    data class WelcomeBack(val days: Int) : MomentLine
    data class Running(val emoji: String, val label: String, val days: Int) : MomentLine
    data class ThisWeek(val count: Int) : MomentLine
}

const val MIN_GAP_DAYS = 3
const val MIN_RUN_DAYS = 3
