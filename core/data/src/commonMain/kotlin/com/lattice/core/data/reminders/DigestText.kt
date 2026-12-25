package com.lattice.core.data.reminders

import kotlinx.datetime.LocalDate

data class DigestNotification(val title: String, val lines: List<String>)

object DigestText {
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** The labels the date dialog offers as chips; written mid-sentence they read lowercase. */
    private val COMMON_LABELS = setOf("birthday", "anniversary")

    /**
     * A date's label as it reads mid-line: "Sam's birthday", but a label the owner typed keeps
     * its own case ("Sam's Diwali", "Sam's Name day").
     */
    fun labelInLine(label: String): String {
        val trimmed = label.trim()
        return if (trimmed.lowercase() in COMMON_LABELS) trimmed.lowercase() else trimmed
    }

    /** English "MMM d", for example "Nov 28". */
    internal fun shortDate(date: LocalDate): String = "${MONTHS[date.month.ordinal]} ${date.day}"

    fun build(notify: List<TodayItem>): DigestNotification {
        val lines = notify.map(::line)
        val title = if (lines.size == 1) lines.single() else "${lines.size} reminders"
        return DigestNotification(title, lines)
    }

    /** One reminder as a single line; the digest and the Today list share it. */
    fun line(item: TodayItem): String = when (item) {
        is DateItem -> {
            val icon = if (DateMath.isBirthday(item.label)) "🎂 " else ""
            val whenText = when {
                item.daysUntil < 0 -> "on ${shortDate(item.on)}"
                item.daysUntil == 0 -> "today"
                item.daysUntil == 1 -> "in 1 day"
                else -> "in ${item.daysUntil} days"
            }
            buildList {
                add("$icon${item.personName}'s ${labelInLine(item.label)} $whenText")
                item.turns?.let {
                    add(
                        if (DateMath.isBirthday(item.label)) {
                            "turns $it"
                        } else if (it == 1) {
                            "1 year"
                        } else {
                            "$it years"
                        },
                    )
                }
                if (item.giftIdeas.isNotEmpty()) add("ideas: ${item.giftIdeas.joinToString(", ")}")
            }.joinToString(" · ")
        }

        is TouchItem -> buildList {
            add(item.personName)
            add(if (item.everyWeeks == 1) "every week" else "every ${item.everyWeeks} weeks")
            item.lastWith?.let { add("last with ${shortDate(it)}") }
            item.opener?.let { add(it) }
        }.joinToString(" · ")
    }
}
