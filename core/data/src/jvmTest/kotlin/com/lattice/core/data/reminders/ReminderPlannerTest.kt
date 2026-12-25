package com.lattice.core.data.reminders

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class ReminderPlannerTest {
    private fun birthday(month: Int, day: Int, headsUp: Int? = 3, year: Int? = 1990, ideas: List<String> = emptyList(), id: Long = 1) =
        DateInput(id, 1, "Sam", "Birthday", month, day, year, true, headsUp, ideas)

    private fun plan(
        today: LocalDate,
        dates: List<DateInput> = emptyList(),
        touches: List<TouchInput> = emptyList(),
        snoozes: Map<String, LocalDate> = emptyMap(),
    ) =
        planToday(today, dates, touches, snoozes)

    private fun touch(lastWith: LocalDate?, enabledOn: LocalDate = LocalDate(2026, 1, 1), weeks: Int = 3) =
        TouchInput(1, "Sam", weeks, enabledOn, lastWith, null)

    @Test fun birthdayHeadsUpWindowDailyThroughTheDay() {
        for (d in 11..14) {
            val p = plan(LocalDate(2027, 3, d), listOf(birthday(3, 14)))
            assertEquals(1, p.items.size, "Mar $d")
            assertEquals(1, p.notify.size)
        }
        assertTrue(plan(LocalDate(2027, 3, 10), listOf(birthday(3, 14))).items.isEmpty())
        assertTrue(plan(LocalDate(2027, 3, 15), listOf(birthday(3, 14))).items.isEmpty())
    }

    @Test fun headsUpOffNeverAppears() {
        assertTrue(plan(LocalDate(2027, 3, 14), listOf(birthday(3, 14, headsUp = null))).items.isEmpty())
    }

    @Test fun feb29BirthdayNotifiesOnFeb28NonLeap() {
        val p = plan(LocalDate(2027, 2, 28), listOf(birthday(2, 29, headsUp = 0, year = 2000)))
        val item = p.notify.single() as DateItem
        assertEquals(LocalDate(2027, 2, 28), item.on)
        assertEquals(27, item.turns)
    }

    @Test fun windowAcrossYearEnd() {
        val item = plan(LocalDate(2026, 12, 30), listOf(birthday(1, 1))).items.single() as DateItem
        assertEquals(2, item.daysUntil)
        assertEquals(LocalDate(2027, 1, 1), item.on)
    }

    @Test fun birthdayCarriesOpenIdeasOnly() {
        val other = DateInput(2, 1, "Sam", "Anniversary", 3, 14, 2000, true, 3, listOf("ring"))
        val p = plan(LocalDate(2027, 3, 14), listOf(birthday(3, 14, ideas = listOf("cookbook")), other))
        val byId = p.items.filterIsInstance<DateItem>().associateBy { it.dateId }
        assertEquals(listOf("cookbook"), byId.getValue(1).giftIdeas)
        assertTrue(byId.getValue(2).giftIdeas.isEmpty())
    }

    @Test fun touchDueAfterNWeeksFromLastWith() {
        val last = LocalDate(2026, 11, 28)
        assertTrue(plan(LocalDate(2026, 12, 18), touches = listOf(touch(last))).items.isEmpty())
        val item = plan(LocalDate(2026, 12, 19), touches = listOf(touch(last))).items.single() as TouchItem
        assertEquals(LocalDate(2026, 12, 19), item.dueOn)
    }

    @Test fun touchWithoutContactCountsFromEnabledOn() {
        val t = touch(null, enabledOn = LocalDate(2026, 11, 28))
        assertEquals(LocalDate(2026, 12, 19), (plan(LocalDate(2026, 12, 19), touches = listOf(t)).items.single() as TouchItem).dueOn)
    }

    @Test fun touchNotifiesOnDueDayThenWeekly() {
        val t = touch(LocalDate(2026, 11, 28))
        val due = LocalDate(2026, 12, 19)
        for (n in 0..14) {
            val p = plan(LocalDate.fromEpochDays(due.toEpochDays() + n), touches = listOf(t))
            assertEquals(1, p.items.size)
            assertEquals(n % 7 == 0, p.notify.isNotEmpty(), "day $n")
        }
    }

    @Test fun snoozedItemOnlyInSnoozed() {
        val today = LocalDate(2027, 3, 14)
        val p = plan(today, listOf(birthday(3, 14)), snoozes = mapOf(dateKey(1) to LocalDate(2027, 3, 15)))
        assertTrue(p.items.isEmpty() && p.notify.isEmpty())
        assertEquals(LocalDate(2027, 3, 15), p.snoozed.single().second)
    }

    @Test fun snoozedDateStaysSnoozedAfterItsWindowCloses() {
        val d = birthday(12, 5, headsUp = 0)
        val snoozes = mapOf(dateKey(1) to LocalDate(2026, 12, 12))
        assertEquals(1, plan(LocalDate(2026, 12, 5), listOf(d), snoozes = snoozes).snoozed.size)
        val p = plan(LocalDate(2026, 12, 6), listOf(d), snoozes = snoozes)
        assertEquals(1, p.snoozed.size)
        assertEquals(LocalDate(2026, 12, 12), p.snoozed.single().second)
        assertTrue(p.items.isEmpty() && p.notify.isEmpty())
        // The row shows the occurrence that just passed, not next year's.
        val item = p.snoozed.single().first as DateItem
        assertEquals(LocalDate(2026, 12, 5), item.on)
        assertEquals(-1, item.daysUntil)
        assertEquals(36, item.turns)
        assertEquals("🎂 Sam's birthday on Dec 5 · turns 36", DigestText.line(item))
        // Once the snooze has expired the date is outside its window again.
        assertTrue(plan(LocalDate(2026, 12, 12), listOf(d), snoozes = snoozes).let { it.items.isEmpty() && it.snoozed.isEmpty() })
    }

    @Test fun snoozedOneTimeDateStaysSnoozedAfterItPasses() {
        val d = DateInput(1, 1, "Sam", "Move", 12, 5, 2026, false, 0, emptyList())
        val snoozes = mapOf(dateKey(1) to LocalDate(2026, 12, 12))
        val p = plan(LocalDate(2026, 12, 6), listOf(d), snoozes = snoozes)
        val item = p.snoozed.single().first as DateItem
        assertEquals(LocalDate(2026, 12, 5), item.on)
        assertEquals(-1, item.daysUntil)
        assertEquals(null, item.turns)
        assertTrue(p.items.isEmpty() && p.notify.isEmpty())
        // Without a snooze, or once it has expired, a passed one-time date is gone.
        assertTrue(plan(LocalDate(2026, 12, 6), listOf(d)).let { it.items.isEmpty() && it.snoozed.isEmpty() })
        assertTrue(plan(LocalDate(2026, 12, 12), listOf(d), snoozes = snoozes).let { it.items.isEmpty() && it.snoozed.isEmpty() })
    }

    @Test fun snoozeEndingTodayNotifiesTouchOffCadence() {
        val t = touch(LocalDate(2026, 11, 28))
        val today = LocalDate(2026, 12, 22) // day 3 after due
        assertTrue(plan(today, touches = listOf(t)).notify.isEmpty())
        val p = plan(today, touches = listOf(t), snoozes = mapOf(touchKey(1) to today))
        assertEquals(1, p.notify.size)
        assertTrue(p.snoozed.isEmpty())
    }

    @Test fun emptyDayHasEmptyNotify() {
        assertEquals(TodayPlan.EMPTY, plan(LocalDate(2027, 3, 14)))
    }

    @Test fun datesComeBeforeTouchesSortedByDays() {
        val p = plan(LocalDate(2027, 3, 12), listOf(birthday(3, 14, id = 1), birthday(3, 13, id = 2)), listOf(touch(LocalDate(2026, 1, 1))))
        assertEquals(listOf("date:2", "date:1", "touch:1"), p.items.map { it.key })
    }
}
