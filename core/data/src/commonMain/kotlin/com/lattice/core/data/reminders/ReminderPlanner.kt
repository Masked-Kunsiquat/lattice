package com.lattice.core.data.reminders

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

fun dateKey(dateId: Long) = "date:$dateId"

fun touchKey(personId: Long) = "touch:$personId"

sealed class TodayItem {
    abstract val key: String
    abstract val personId: Long
}

data class DateItem(
    val dateId: Long,
    override val personId: Long,
    val personName: String,
    val label: String,
    val on: LocalDate,
    val daysUntil: Int,
    val turns: Int?,
    val giftIdeas: List<String>,
) : TodayItem() {
    override val key: String get() = dateKey(dateId)
}

data class TouchItem(
    override val personId: Long,
    val personName: String,
    val everyWeeks: Int,
    val lastWith: LocalDate?,
    val dueOn: LocalDate,
    val opener: String?,
) : TodayItem() {
    override val key: String get() = touchKey(personId)
}

data class TodayPlan(
    val items: List<TodayItem>,
    val notify: List<TodayItem>,
    val snoozed: List<Pair<TodayItem, LocalDate>>,
) {
    companion object {
        val EMPTY = TodayPlan(emptyList(), emptyList(), emptyList())
    }
}

/** [giftIdeas] are the open Idea texts, already filtered to a birthday by the caller. */
data class DateInput(
    val dateId: Long,
    val personId: Long,
    val personName: String,
    val label: String,
    val month: Int,
    val day: Int,
    val year: Int?,
    val repeatsYearly: Boolean,
    val headsUpDays: Int?,
    val giftIdeas: List<String>,
)

data class TouchInput(
    val personId: Long,
    val personName: String,
    val everyWeeks: Int,
    val enabledOn: LocalDate,
    val lastWith: LocalDate?,
    val opener: String?,
)

/** This date's occurrence in the year before [upcoming], if it is a yearly one that has already passed. */
private fun justPassed(d: DateInput, upcoming: LocalDate, today: LocalDate): LocalDate? {
    if (!d.repeatsYearly) return null
    val year = upcoming.year - 1
    if (d.year != null && year < d.year) return null
    val day = if (d.month == 2 && d.day == 29 && !DateMath.isLeapYear(year)) 28 else d.day
    val previous = LocalDate(year, d.month, day)
    return previous.takeIf { it < today && it.daysUntil(today) <= today.daysUntil(upcoming) }
}

/** A one-time date that has already passed: shown only while a snooze keeps it. */
private fun passedOnce(d: DateInput, today: LocalDate): LocalDate? {
    if (d.repeatsYearly || d.year == null) return null
    return DateMath.nextOccurrence(d.month, d.day, d.year, false, LocalDate(d.year, 1, 1))?.takeIf { it < today }
}

/** Pure: what is current, what the digest sends and what is snoozed on [today]. */
fun planToday(
    today: LocalDate,
    dates: List<DateInput>,
    touches: List<TouchInput>,
    snoozes: Map<String, LocalDate>,
): TodayPlan {
    val dateItems = dates.mapNotNull { d ->
        val headsUp = d.headsUpDays ?: return@mapNotNull null
        val snoozedUntil = snoozes[dateKey(d.dateId)]
        val stillSnoozed = snoozedUntil != null && snoozedUntil > today
        val upcoming = DateMath.nextOccurrence(d.month, d.day, d.year, d.repeatsYearly, today)
            ?: passedOnce(d, today)?.takeIf { stillSnoozed }
            ?: return@mapNotNull null
        if (today.daysUntil(upcoming) > headsUp && !stillSnoozed) return@mapNotNull null
        // Kept only by its snooze, past its window: show the occurrence that just passed, not next year's.
        val next = if (today.daysUntil(upcoming) > headsUp) justPassed(d, upcoming, today) ?: upcoming else upcoming
        val until = today.daysUntil(next)
        val turns = if (d.year != null && d.repeatsYearly) (next.year - d.year).takeIf { it > 0 } else null
        DateItem(
            dateId = d.dateId,
            personId = d.personId,
            personName = d.personName,
            label = d.label,
            on = next,
            daysUntil = until,
            turns = turns,
            giftIdeas = if (DateMath.isBirthday(d.label)) d.giftIdeas else emptyList(),
        )
    }.sortedWith(compareBy<DateItem> { it.daysUntil }.thenBy { it.dateId })

    val touchItems = touches.mapNotNull { t ->
        val dueOn = (t.lastWith ?: t.enabledOn).plus(t.everyWeeks * 7, DateTimeUnit.DAY)
        if (today < dueOn) return@mapNotNull null
        TouchItem(t.personId, t.personName, t.everyWeeks, t.lastWith, dueOn, t.opener)
    }.sortedWith(compareBy<TouchItem> { it.dueOn }.thenBy { it.personId })

    val items = ArrayList<TodayItem>()
    val notify = ArrayList<TodayItem>()
    val snoozed = ArrayList<Pair<TodayItem, LocalDate>>()
    for (item in dateItems + touchItems) {
        val until = snoozes[item.key]
        if (until != null && until > today) {
            snoozed += item to until
            continue
        }
        items += item
        when (item) {
            is DateItem -> notify += item

            is TouchItem ->
                if (item.dueOn.daysUntil(today) % 7 == 0 || until == today) notify += item
        }
    }
    return TodayPlan(items, notify, snoozed)
}
