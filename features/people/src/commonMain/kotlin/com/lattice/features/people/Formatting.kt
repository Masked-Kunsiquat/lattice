package com.lattice.features.people

import androidx.compose.runtime.Composable
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.model.Gift
import com.lattice.core.data.model.PersonDateView
import com.lattice.core.data.reminders.DateMath
import com.lattice.core.data.repository.StayInTouchView
import com.lattice.features.people.resources.stay_in_touch_due_now
import com.lattice.features.people.resources.stay_in_touch_next_by
import kotlinx.datetime.LocalDate
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.date_today
import com.lattice.features.people.resources.date_in_days
import com.lattice.features.people.resources.date_years
import com.lattice.features.people.resources.gift_idea
import com.lattice.features.people.resources.gift_bought
import com.lattice.features.people.resources.gift_given
import com.lattice.features.people.resources.stay_in_touch_every
import com.lattice.features.people.resources.stay_in_touch_every_week
import com.lattice.features.people.resources.stay_in_touch_line
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.people.resources.date_turns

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
@Composable
internal fun formatDaysUntil(days: Int): String =
    if (days == 0) stringResource(Res.string.date_today) else pluralStringResource(Res.plurals.date_in_days, days, days)

/**
 * One date row: `🎂 Birthday · Mar 14 (in 99 days) · turns 37`. A yearly date shows its next
 * month and day; a once-date shows its full date, and no "in N days" once it has passed. Only a
 * birthday "turns"; another dated yearly date shows its count of years.
 */
@Composable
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
    val age = view.turns?.takeIf { d.repeatsYearly }?.let {
        if (birthday) pluralStringResource(Res.plurals.date_turns, it, it) else pluralStringResource(Res.plurals.date_years, it, it)
    }
    return prefix + listOfNotNull(d.label, whenText, age).joinToString(" · ")
}

@Composable
internal fun GiftStatus.label(): String = when (this) {
    GiftStatus.IDEA -> stringResource(Res.string.gift_idea)
    GiftStatus.BOUGHT -> stringResource(Res.string.gift_bought)
    GiftStatus.GIVEN -> stringResource(Res.string.gift_given)
}

/** `Idea · That cookbook · Birthday`, or `Given · Board game · Christmas · Dec 25, 2026`. */
@Composable
internal fun formatGiftRow(gift: Gift): String {
    val date = when (gift.status) {
        GiftStatus.IDEA -> null
        GiftStatus.BOUGHT -> gift.boughtOn?.let(::formatDate)
        GiftStatus.GIVEN -> gift.givenOn?.let(::formatDate)
    }
    return listOfNotNull(gift.status.label(), gift.text, gift.occasion, date).joinToString(" · ")
}

/** `Stay in touch: every 3 weeks · next by Dec 19` (with the year when it is not [today]'s), or `… · due now` once it is due. */
@Composable
internal fun formatStayInTouch(today: LocalDate, view: StayInTouchView): String {
    // 1 is its own phrase. The plural keeps the number in every form: a locale's "one" can be 21 (Russian).
    val every = if (view.everyWeeks == 1) {
        stringResource(Res.string.stay_in_touch_every_week)
    } else {
        pluralStringResource(Res.plurals.stay_in_touch_every, view.everyWeeks, view.everyWeeks)
    }
    val next = if (view.due) stringResource(Res.string.stay_in_touch_due_now) else stringResource(Res.string.stay_in_touch_next_by, formatShortDate(view.dueOn, today))
    return stringResource(Res.string.stay_in_touch_line, "$every · $next")
}
