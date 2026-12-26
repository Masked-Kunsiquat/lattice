package com.lattice.features.people.today

import com.lattice.core.data.reminders.DateItem
import com.lattice.core.data.reminders.DateMath
import com.lattice.core.data.reminders.TodayItem
import com.lattice.core.data.reminders.TouchItem
import com.lattice.core.ui.text.formatShortDate
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.date_turns
import com.lattice.features.people.resources.date_years
import com.lattice.features.people.resources.digest_date
import com.lattice.features.people.resources.digest_every_week
import com.lattice.features.people.resources.digest_every_weeks
import com.lattice.features.people.resources.digest_ideas
import com.lattice.features.people.resources.people_today_in_days
import com.lattice.features.people.resources.people_today_on
import com.lattice.features.people.resources.people_today_when_today
import com.lattice.features.people.resources.today_last_with
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

/** The labels the date dialog offers as chips; written mid-sentence they read lowercase. */
private val COMMON_LABELS = setOf("birthday", "anniversary")

/**
 * A date's label as it reads mid-line: "Sam's birthday", but a label the owner typed keeps
 * its own case ("Sam's Diwali", "Sam's Name day").
 */
internal fun labelInLine(label: String): String {
    val trimmed = label.trim()
    return if (trimmed.lowercase() in COMMON_LABELS) trimmed.lowercase() else trimmed
}

/**
 * One reminder as one line of the daily notification: "🎂 Sam's birthday in 3 days · turns 37 · ideas: cookbook",
 * "Sam · every 3 weeks · last with Nov 28 · Started a new job".
 */
suspend fun digestLine(item: TodayItem, today: LocalDate): String = when (item) {
    is DateItem -> {
        val birthday = DateMath.isBirthday(item.label)
        val whenText = when {
            item.daysUntil < 0 -> getString(Res.string.people_today_on, formatShortDate(item.on, today))
            item.daysUntil == 0 -> getString(Res.string.people_today_when_today)
            else -> getPluralString(Res.plurals.people_today_in_days, item.daysUntil, item.daysUntil)
        }
        listOfNotNull(
            (if (birthday) "🎂 " else "") + getString(Res.string.digest_date, item.personName, labelInLine(item.label), whenText),
            item.turns?.let { getPluralString(if (birthday) Res.plurals.date_turns else Res.plurals.date_years, it, it) },
            item.giftIdeas.takeIf { it.isNotEmpty() }?.let { getString(Res.string.digest_ideas, it.joinToString(", ")) },
        )
    }

    is TouchItem -> listOfNotNull(
        item.personName,
        // 1 is its own phrase. The plural keeps the number in every form: a locale's "one" can be 21 (Russian).
        if (item.everyWeeks ==
            1
        ) {
            getString(Res.string.digest_every_week)
        } else {
            getPluralString(Res.plurals.digest_every_weeks, item.everyWeeks, item.everyWeeks)
        },
        item.lastWith?.let { getString(Res.string.today_last_with, formatShortDate(it, today)) },
        item.opener,
    )
}.joinToString(" · ")
