package com.lattice.core.data.insights

/** The person page's one line about mood on days with someone (mood only, all time). */
sealed interface PersonLine {
    /** Never marked "with". */
    data object None : PersonLine

    /** Fewer than [MIN_DAYS] on a side; [have] is the smaller side. */
    data class Thin(val have: Int) : PersonLine

    /** Tested, and no clear difference. */
    data class Unclear(val withDays: Int) : PersonLine

    /** A clear difference, in faces: [estimate] = with − without, with its 95% range. */
    data class Holds(val withDays: Int, val estimate: Double, val low: Double, val high: Double) : PersonLine
}

/**
 * [personId]'s line over [data] (load all time). The population is the mood days from the first
 * day anyone was marked "with": before that, a day without them says nothing. One test, so no
 * Benjamini–Hochberg; it holds at p < 0.05.
 */
fun personLine(data: InsightsData, personId: Long): PersonLine {
    val withDays = data.contactDays[personId].orEmpty()
    val first = data.firstContactDay
    if (withDays.isEmpty() || first == null) return PersonLine.None
    val unit = Metric.MOOD.unit()
    val (with, without) = data.days
        .filter { it.mood != null && it.date >= first }
        .partition { it.date in withDays }
    val have = minOf(with.size, without.size)
    if (have < MIN_DAYS) return PersonLine.Thin(have)
    val w = compareDays(with.map { DayValue(it.date, it.mood!! / unit) }, without.map { DayValue(it.date, it.mood!! / unit) })
    return if (w == null || w.p >= 0.05) PersonLine.Unclear(with.size) else PersonLine.Holds(with.size, w.estimate, w.low, w.high)
}
