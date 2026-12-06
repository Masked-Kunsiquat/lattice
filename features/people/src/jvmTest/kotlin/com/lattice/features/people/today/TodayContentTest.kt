package com.lattice.features.people.today

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.reminders.DateItem
import com.lattice.core.data.reminders.TodayPlan
import com.lattice.core.data.reminders.TouchItem
import com.lattice.core.ui.theme.LatticeTheme
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val BIRTHDAY = DateItem(1, 7, "Sam", "Birthday", LocalDate(2026, 12, 4), 0, 36, emptyList())
private val TOUCH = TouchItem(8, "Alex", 2, LocalDate(2026, 11, 1), LocalDate(2026, 11, 15), null)

private class Recording : TodayActions {
    val calls = mutableListOf<String>()
    override fun snooze(key: String, days: Int) { calls += "snooze($key,$days)" }
    override fun unsnooze(key: String) { calls += "unsnooze($key)" }
}

@OptIn(ExperimentalTestApi::class)
class TodayContentTest {
    private fun ComposeUiTest.show(plan: TodayPlan?, actions: TodayActions = Recording(), opened: MutableList<Long> = mutableListOf()) {
        setContent {
            LatticeTheme {
                TodayContent(plan, actions, message = null, onMessageShown = {}, onOpenPerson = { opened += it }, onBack = {})
            }
        }
    }

    @Test fun rowOpensPerson() = runComposeUiTest {
        val opened = mutableListOf<Long>()
        show(TodayPlan(listOf(BIRTHDAY, TOUCH), emptyList(), emptyList()), opened = opened)
        onNodeWithTag("today-open-touch:8").performClick()
        onNodeWithTag("today-open-date:1").performClick()
        assertEquals(listOf(8L, 7L), opened)
    }

    @Test fun snoozeActions() = runComposeUiTest {
        val actions = Recording()
        show(TodayPlan(listOf(BIRTHDAY), emptyList(), emptyList()), actions)
        onNodeWithTag("snooze-1-date:1").performClick()
        onNodeWithTag("snooze-7-date:1").performClick()
        assertEquals(listOf("snooze(date:1,1)", "snooze(date:1,7)"), actions.calls)
    }

    @Test fun snoozedSectionShowsUntilAndUnsnooze() = runComposeUiTest {
        val actions = Recording()
        show(TodayPlan(listOf(BIRTHDAY), emptyList(), listOf(TOUCH to LocalDate(2026, 12, 11))), actions)
        onNodeWithText("Snoozed").assertExists()
        onNodeWithText("until Dec 11, 2026").assertExists()
        onNodeWithTag("unsnooze-touch:8").performClick()
        assertEquals(listOf("unsnooze(touch:8)"), actions.calls)
    }

    @Test fun emptyShowsNothingToday() = runComposeUiTest {
        show(TodayPlan.EMPTY)
        onNodeWithText("Nothing today.").assertExists()
    }
}
