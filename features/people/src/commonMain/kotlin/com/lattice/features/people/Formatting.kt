package com.lattice.features.people

import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.model.Gift
import com.lattice.core.data.model.PersonDateView
import com.lattice.core.data.reminders.DateMath
import com.lattice.core.data.repository.StayInTouchView
import kotlinx.datetime.LocalDate

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** `Mar`, for month 3. */
internal fun monthName(month: Int): String = MONTHS[month - 1]

/** `Dec 4, 2026`. */
internal fun formatDate(date: LocalDate): String = "${MONTHS[date.month.ordinal]} ${date.day}, ${date.year}"

/** `Dec 4`. */
internal fun formatShortDate(date: LocalDate): String = "${MONTHS[date.month.ordinal]} ${date.day}"

/** "Dec 4" in [today]'s year, "Dec 4, 2025" in any other year. */
internal fun formatShortDate(date: LocalDate, today: LocalDate): String =
    if (date.year == today.year) formatShortDate(date) else "${formatShortDate(date)}, ${date.year}"

/** `(today)`, `(in 1 day)`, `(in 99 days)`. */
internal fun formatDaysUntil(days: Int): String = when (days) {
    0 -> "(today)"
    1 -> "(in 1 day)"
    else -> "(in $days days)"
}

/**
 * One date row: `🎂 Birthday · Mar 14 (in 99 days) · turns 37`. A yearly date shows its next
 * month and day; a once-date shows its full date, and no "in N days" once it has passed. Only a
 * birthday "turns"; another dated yearly date shows its count of years.
 */
internal fun formatDateRow(view: PersonDateView): String {
    val d = view.date
    val birthday = DateMath.isBirthday(d.label)
    val prefix = if (birthday) "🎂 " else ""
    val shown = view.next
    val whenText = when {
        shown == null -> d.year?.let { formatDate(LocalDate(it, d.month, d.day)) } ?: "${monthName(d.month)} ${d.day}"
        d.repeatsYearly -> "${formatShortDate(shown)} ${formatDaysUntil(view.daysUntil ?: 0)}"
        else -> "${formatDate(shown)} ${formatDaysUntil(view.daysUntil ?: 0)}"
    }
    val age = view.turns?.takeIf { d.repeatsYearly }?.let { if (birthday) "turns $it" else if (it == 1) "1 year" else "$it years" }
    return prefix + listOfNotNull(d.label, whenText, age).joinToString(" · ")
}

internal fun GiftStatus.label(): String = when (this) {
    GiftStatus.IDEA -> "Idea"
    GiftStatus.BOUGHT -> "Bought"
    GiftStatus.GIVEN -> "Given"
}

/** `Idea · That cookbook · Birthday`, or `Given · Board game · Christmas · Dec 25, 2026`. */
internal fun formatGiftRow(gift: Gift): String {
    val date = when (gift.status) {
        GiftStatus.IDEA -> null
        GiftStatus.BOUGHT -> gift.boughtOn?.let(::formatDate)
        GiftStatus.GIVEN -> gift.givenOn?.let(::formatDate)
    }
    return listOfNotNull(gift.status.label(), gift.text, gift.occasion, date).joinToString(" · ")
}

/** `Stay in touch: every 3 weeks · last with Nov 28`, or `Stay in touch: off`. */
internal fun formatStayInTouch(view: StayInTouchView?): String {
    if (view == null) return "Stay in touch: off"
    val every = if (view.everyWeeks == 1) "every week" else "every ${view.everyWeeks} weeks"
    val last = view.lastWith?.let { " · last with ${formatShortDate(it)}" }.orEmpty()
    return "Stay in touch: $every$last"
}
