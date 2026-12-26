package com.lattice.features.people.today

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lattice.core.data.reminders.DateItem
import com.lattice.core.data.reminders.TodayPlan
import com.lattice.core.data.reminders.TouchItem
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

private val BIRTHDAY = DateItem(1, 7, "Sam", "Birthday", LocalDate(2026, 12, 4), 0, 36, emptyList())
private val TOUCH = TouchItem(8, "Alex", 2, LocalDate(2026, 11, 1), LocalDate(2026, 11, 15), null)

private class Recording : TodayActions {
    val calls = mutableListOf<String>()
    override fun snooze(key: String, days: Int) {
        calls += "snooze($key,$days)"
    }
    override fun unsnooze(key: String) {
        calls += "unsnooze($key)"
    }
}

@OptIn(ExperimentalTestApi::class)
class TodayContentTest {
    private fun ComposeUiTest.show(
        plan: TodayPlan?,
        actions: TodayActions = Recording(),
        opened: MutableList<Long> = mutableListOf(),
        checkIns: MutableList<Long> = mutableListOf(),
        today: LocalDate = LocalDate(2026, 12, 4),
        fontScale: Float? = null,
    ) {
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (fontScale == null) density else Density(density.density, fontScale)) {
                LatticeTheme {
                    Box(if (fontScale == null) Modifier else Modifier.width(360.dp)) {
                        TodayContent(
                            plan,
                            today,
                            actions,
                            message = null,
                            onMessageShown = {},
                            onOpenPerson = { opened += it },
                            onCheckIn = { checkIns += it },
                            onBack = {},
                        )
                    }
                }
            }
        }
    }

    /** Large text on a narrow phone: each snooze button keeps a usable width (a Row would squeeze the last to 0 dp). */
    @Test fun snoozeButtonsStayReachableWithLargeText() = runComposeUiTest {
        val actions = Recording()
        show(TodayPlan(listOf(TOUCH), emptyList(), emptyList()), actions, fontScale = 2f)
        val root = onRoot().getBoundsInRoot()
        for (tag in listOf("snooze-1-touch:8", "snooze-7-touch:8")) {
            val b = onNodeWithTag(tag).getBoundsInRoot()
            kotlin.test.assertTrue(b.right <= root.right && b.right - b.left >= 40.dp, "$tag is clipped: $b in $root")
        }
        onNodeWithTag("snooze-7-touch:8").performClick()
        assertEquals(listOf("snooze(touch:8,7)"), actions.calls)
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
        onNodeWithTag("today-snoozed").performClick()
        onNodeWithText("Until Dec 11").assertExists()
        onNodeWithTag("unsnooze-touch:8").performClick()
        assertEquals(listOf("unsnooze(touch:8)"), actions.calls)
    }

    @Test fun emptyShowsNothingToday() = runComposeUiTest {
        show(TodayPlan(emptyList(), emptyList(), emptyList()))
        onNodeWithText("Nothing today.").assertExists()
    }

    @Test fun dateCardWording() = runComposeUiTest {
        val inThree = DateItem(3, 5, "Ria", "Birthday", LocalDate(2026, 12, 7), 3, null, emptyList())
        val diwali = DateItem(2, 9, "Ana K.", "Diwali", LocalDate(2026, 12, 5), 1, 5, emptyList())
        val past = DateItem(4, 6, "Lou", "Anniversary", LocalDate(2026, 12, 2), -2, null, emptyList())
        val gifts = DateItem(5, 10, "Mo", "Birthday", LocalDate(2026, 12, 4), 0, null, listOf("book", "scarf"))
        show(TodayPlan(listOf(BIRTHDAY, inThree, diwali, past, gifts), emptyList(), emptyList()))
        onNodeWithText("🎂 Sam's birthday").assertExists()
        onNodeWithText("Today · turns 36").assertExists()
        onNodeWithText("In 3 days").assertExists()
        onNodeWithText("Ana K.'s Diwali").assertExists()
        onNodeWithText("In 1 day · 5 years").assertExists()
        onNodeWithText("On Dec 2").assertExists()
        onNodeWithText("Gift ideas: book, scarf").assertExists()
        assertEquals(1, onAllNodesWithText("Gift ideas", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun touchCardWording() = runComposeUiTest {
        val withOpener = TouchItem(8, "Alex", 2, LocalDate(2026, 11, 1), LocalDate(2026, 11, 15), "Ask about the move")
        val never = TouchItem(9, "Bea", 1, null, LocalDate(2026, 12, 1), null)
        show(TodayPlan(listOf(withOpener, never), emptyList(), emptyList()))
        onNodeWithText("Stay in touch with Alex").assertExists()
        onNodeWithText("Every 2 weeks · last with Nov 1").assertExists()
        onNodeWithText("“Ask about the move”").assertExists()
        onNodeWithText("Every week · no entries with them yet").assertExists()
        assertEquals(1, onAllNodesWithText("“", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun checkInOnlyOnStayInTouchCards() = runComposeUiTest {
        val checkIns = mutableListOf<Long>()
        show(TodayPlan(listOf(BIRTHDAY, TOUCH), emptyList(), emptyList()), checkIns = checkIns)
        onNodeWithTag("today-checkin-touch:8").assertTextEquals("Check in with Alex")
        onNodeWithTag("today-checkin-touch:8").performClick()
        assertEquals(listOf(8L), checkIns)
        onNodeWithTag("today-checkin-date:1").assertDoesNotExist()
    }

    @Test fun snoozedFoldIsClosedAndCounts() = runComposeUiTest {
        val actions = Recording()
        val opened = mutableListOf<Long>()
        val snoozed = listOf(TOUCH to LocalDate(2026, 12, 11), BIRTHDAY to LocalDate(2026, 12, 8))
        show(TodayPlan(emptyList(), emptyList(), snoozed), actions, opened)
        onNodeWithText("Snoozed (2)").assertExists()
        onNodeWithTag("unsnooze-touch:8").assertDoesNotExist()
        onNodeWithTag("today-snoozed").performClick()
        onNodeWithTag("unsnooze-date:1").assertExists()
        onNodeWithTag("unsnooze-touch:8").performClick()
        assertEquals(listOf("unsnooze(touch:8)"), actions.calls)
        onNodeWithTag("today-open-touch:8").performClick()
        assertEquals(listOf(8L), opened)
    }

    @Test fun nothingDueShowsTheFoldUnderIt() = runComposeUiTest {
        show(TodayPlan(emptyList(), emptyList(), listOf(TOUCH to LocalDate(2026, 12, 11))))
        onNodeWithTag("today-empty").assertExists()
        onNodeWithTag("today-snoozed").assertExists()
    }

    @Test fun datesAcrossTheNewYear() = runComposeUiTest {
        val past = DateItem(6, 7, "Sam", "Diwali", LocalDate(2026, 12, 30), -3, null, emptyList())
        show(
            TodayPlan(listOf(past), emptyList(), listOf(TOUCH to LocalDate(2027, 1, 9))),
            today = LocalDate(2027, 1, 2),
        )
        onNodeWithText("On Dec 30, 2026").assertExists()
        onNodeWithTag("today-snoozed").performClick()
        onNodeWithText("Until Jan 9").assertExists()
    }
}
