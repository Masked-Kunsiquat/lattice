package com.lattice.features.journal.timeline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isNotDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.journal.timeline.composer.Composer
import com.lattice.features.journal.timeline.composer.ComposerUiState
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** The flipped timeline (#129): opens at today, a month title that follows, a week strip. */
@OptIn(ExperimentalTestApi::class)
class TimelineScreenTest {
    private val today = LocalDate(2026, 12, 16)

    /** One entry a day for [count] days back from [today], each saying which day it is. */
    private fun days(count: Int): List<DaySection> = (0 until count).map { back ->
        val date = today.minus(DatePeriod(days = back))
        val at: Instant = date.atStartOfDayIn(TimeZone.UTC) + 12.hours
        DaySection(date, null, listOf(TimelineItem(back + 1L, EntryKind.ENTRY, at, date, null, "Entry for $date", emptyList(), emptyList(), emptyList())))
    }

    private fun androidx.compose.ui.test.ComposeUiTest.show(days: List<DaySection>, onFace: (Face) -> Unit = {}) {
        val state = TimelineUiState(
            days = days,
            loaded = true,
            marks = days.associate { it.date to DayMark.Plain },
            firstDay = days.lastOrNull()?.date,
        )
        setContent {
            LatticeTheme {
                Box(Modifier.size(400.dp, 700.dp)) {
                    TimelineContent(
                        state, today, onOpen = {}, onSearch = {}, photo = { _, _, _ -> },
                        composer = { Composer(ComposerUiState(), TextFieldState(), onFace = onFace, onSend = {}, onOpen = {}) },
                    )
                }
            }
        }
    }

    @Test fun itOpensAtToday() = runComposeUiTest {
        show(days(60))
        onNodeWithText("Entry for $today").assertIsDisplayed()
        onNodeWithText("Entry for ${today.minus(DatePeriod(days = 59))}").assertDoesNotExist()
        // Flipped: today sits below yesterday, at the bottom, like a chat.
        val todayTop = onNodeWithText("Entry for $today").fetchSemanticsNode().boundsInRoot.top
        val yesterdayTop = onNodeWithText("Entry for ${today.minus(DatePeriod(days = 1))}").fetchSemanticsNode().boundsInRoot.top
        assertTrue(todayTop > yesterdayTop, "today at $todayTop, yesterday at $yesterdayTop")
    }

    @Test fun headingsReadTodayYesterdayThenDates() = runComposeUiTest {
        val list = listOf(today, LocalDate(2026, 12, 15), LocalDate(2026, 12, 10), LocalDate(2025, 12, 15)).mapIndexed { i, d ->
            DaySection(d, null, listOf(TimelineItem(i + 1L, EntryKind.ENTRY, d.atStartOfDayIn(TimeZone.UTC), d, null, "x$i", emptyList(), emptyList(), emptyList())))
        }
        show(list)
        for (heading in listOf("TODAY", "YESTERDAY", "THU 10 DEC", "MON 15 DEC 2025")) onNodeWithText(heading).assertExists()
    }

    @Test fun theTitleFollowsTheScroll() = runComposeUiTest {
        mainClock.autoAdvance = true
        show(days(90))
        onNodeWithTag("timeline-title").assertTextIs("December")
        onNodeWithTag("timeline-list").performScrollToKey("day-${LocalDate(2026, 10, 31)}")
        waitForIdle()
        onNodeWithTag("timeline-title").assertTextIs("October")
    }

    @Test fun swipingTheStripNeverPassesToday() = runComposeUiTest {
        mainClock.autoAdvance = true
        show(days(30))
        onNodeWithTag("strip-day-$today").assertIsDisplayed()
        onNodeWithTag("week-strip").performTouchInput { swipeLeft() }
        waitForIdle()
        onNodeWithTag("strip-day-$today").assertIsDisplayed()
        onNodeWithTag("week-strip").performTouchInput { swipeRight() }
        waitForIdle()
        onNodeWithTag("strip-day-${today.minus(DatePeriod(days = 7))}").assertIsDisplayed()
        assertTrue(onNodeWithTag("strip-day-$today").isNotDisplayed())
    }

    @Test fun aStripDayTapScrollsTheList() = runComposeUiTest {
        mainClock.autoAdvance = true
        show(days(60))
        val day = today.minus(DatePeriod(days = 6))
        onNodeWithText("Entry for $day").assertDoesNotExist()
        onNodeWithTag("strip-day-$day").performClick()
        waitForIdle()
        onNodeWithText("Entry for $day").assertIsDisplayed()
    }

    @Test fun aFaceOnTheComposerReachesTheTimeline() = runComposeUiTest {
        val faces = mutableListOf<Face>()
        show(days(3), onFace = { faces += it })
        onNodeWithContentDescription("Great").performClick()
        assertEquals(listOf(Face.GREAT), faces)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertTextIs(text: String) {
        val shown = fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text }
        assertEquals(text, shown)
    }

    /**
     * A new entry saved while away shows on return (the review's case): the timeline comes back with
     * its saved scroll and the old list, then the new row arrives. It must show, not sit below the
     * screen because the list kept the old newest row in place.
     */
    @Test fun aNewEntryShowsOnReturn() = runComposeUiTest {
        mainClock.autoAdvance = true
        val old = days(30)
        val state = mutableStateOf(TimelineUiState(days = old, loaded = true, marks = old.associate { it.date to DayMark.Plain }, firstDay = old.last().date))
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })
        var shown by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                LatticeTheme {
                    Box(Modifier.size(400.dp, 700.dp)) {
                        if (shown) TimelineContent(state.value, today, onOpen = {}, onSearch = {}, photo = { _, _, _ -> })
                    }
                }
            }
        }
        // Leave (the editor opens), then come back to the old list.
        val saved = runOnIdle { registry.performSave() }
        shown = false
        waitForIdle()
        registry = SaveableStateRegistry(saved) { true }
        shown = true
        waitForIdle()
        onNodeWithText("Entry for $today").assertIsDisplayed()
        // The saved entry arrives.
        val fresh = TimelineItem(999, EntryKind.ENTRY, today.atStartOfDayIn(TimeZone.UTC) + 20.hours, today, null, "Just written", emptyList(), emptyList(), emptyList())
        runOnIdle {
            val days = state.value.days
            state.value = state.value.copy(days = listOf(days[0].copy(items = listOf(fresh) + days[0].items)) + days.drop(1))
        }
        waitForIdle()
        onNodeWithText("Just written").assertIsDisplayed()
    }

    /** Back from an entry with nothing new, the list stays where it was, even one row up. */
    @Test fun anUnchangedListKeepsItsPlaceOnReturn() = runComposeUiTest {
        val state = TimelineUiState(days = days(30), loaded = true, marks = emptyMap(), firstDay = today.minus(DatePeriod(days = 29)))
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })
        var shown by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                LatticeTheme {
                    Box(Modifier.size(400.dp, 700.dp)) {
                        if (shown) TimelineContent(state, today, onOpen = {}, onSearch = {}, photo = { _, _, _ -> })
                    }
                }
            }
        }
        // One step up: today's heading at the bottom, today's row mostly below it.
        onNodeWithTag("timeline-list").performScrollToKey("day-$today")
        waitForIdle()
        val before = onNodeWithText("Entry for $today").getUnclippedBoundsInRoot().top
        val saved = runOnIdle { registry.performSave() }
        shown = false
        waitForIdle()
        registry = SaveableStateRegistry(saved) { true }
        shown = true
        waitForIdle()
        assertEquals(before, onNodeWithText("Entry for $today").getUnclippedBoundsInRoot().top)
    }

    /** The list follows a new newest row only from where the old newest row still was, however far it moved. */
    @Test fun theListFollowsANewEntryOnlyFromTheBottom() {
        // A new day's first entry pushes the old newest row up two (the row and its heading).
        assertTrue(followsNewest(seen = 1, newest = 2, firstVisible = 2, seenIndex = 2))
        assertTrue(followsNewest(seen = 1, newest = 2, firstVisible = 0, seenIndex = 1))
        // Nothing new: a restored place stays.
        assertEquals(false, followsNewest(seen = 1, newest = 1, firstVisible = 1, seenIndex = 1))
        // Read further up: stays.
        assertEquals(false, followsNewest(seen = 1, newest = 2, firstVisible = 9, seenIndex = 1))
        // The first list, or the old newest gone: nothing to follow from.
        assertEquals(false, followsNewest(seen = null, newest = 2, firstVisible = 0, seenIndex = null))
        assertEquals(false, followsNewest(seen = 1, newest = 2, firstVisible = 0, seenIndex = null))
    }

    /** Tapping the journal's first day shows that day, though the list can't scroll past its top. */
    @Test fun aTapOnTheFirstDayShowsIt() = runComposeUiTest {
        mainClock.autoAdvance = true
        show(days(10))
        val first = today.minus(DatePeriod(days = 9))
        onNodeWithTag("week-strip").performTouchInput { swipeRight() }
        waitForIdle()
        onNodeWithTag("strip-day-$first").performClick()
        waitForIdle()
        onNodeWithText("Entry for $first").assertIsDisplayed()
        onNodeWithText(headingDate(first, today).uppercase()).assertIsDisplayed()
    }

    /** TalkBack hears which day is today and which days hold entries without a mood (the dot). */
    @Test fun stripDaysSayTodayAndEntries() = runComposeUiTest {
        show(days(3))
        val todayLabel = onNodeWithTag("strip-day-$today").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertTrue(todayLabel.endsWith("today"), todayLabel)
        val yesterday = today.minus(DatePeriod(days = 1))
        val plain = onNodeWithTag("strip-day-$yesterday").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertEquals("${headingDate(yesterday, today)}, has entries", plain)
        val empty = today.minus(DatePeriod(days = 5))
        assertEquals(headingDate(empty, today), onNodeWithTag("strip-day-$empty").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single())
    }

    @Test fun dayHeadingsAreHeadingsReadInTheirOwnCase() = runComposeUiTest {
        show(days(3))
        onNodeWithContentDescription("Yesterday").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }
}
