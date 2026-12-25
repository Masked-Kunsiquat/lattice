package com.lattice.features.insights

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.insights.InsightRow
import com.lattice.core.data.insights.InsightRows
import com.lattice.core.data.insights.Metric
import com.lattice.core.data.insights.RowSubject
import com.lattice.core.data.insights.Span
import com.lattice.core.data.insights.ThinRow
import com.lattice.core.data.insights.TrendPoint
import com.lattice.core.data.mood.Face
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

private const val FOOTNOTE = "\"Tends to go with\" is not \"causes\". Each row compares days with it to days without, in the span above, " +
    "and shows only differences that hold up after checking every row. Tap a row to read those days."

@OptIn(ExperimentalTestApi::class)
class InsightsContentTest {
    private val from = LocalDate(2026, 1, 1)
    private val to = LocalDate(2026, 12, 17)
    private val exercise = TrackerEntity(id = 3, tag = "exercise", label = "exercise", emoji = "🏃", kind = TrackerKind.TOGGLE, onBoard = true, boardOrder = 0)
    private val reading = exercise.copy(id = 4, tag = "reading", label = "reading", emoji = "📖")
    private val better = InsightRow(RowSubject.Tracker(exercise, null), withDays = 118, withoutDays = 232, estimate = 0.6, low = 0.3, high = 0.9)
    private val monday = InsightRow(RowSubject.Weekday(DayOfWeek.MONDAY), withDays = 50, withoutDays = 300, estimate = -0.3, low = -0.5, high = -0.1)

    private fun ready(
        rows: InsightRows = InsightRows(listOf(better), listOf(monday), emptyList(), emptyList(), weekdaysHidden = false),
        span: Span = Span.YEAR,
        metric: Metric = Metric.MOOD,
        calendar: Map<LocalDate, Face> = emptyMap(),
        trend: List<TrendPoint> = emptyList(),
    ) = InsightsView.Ready(span, metric, year = 2026, rows, from, to, years = 2025..2026, calendar = calendar, trend = trend)

    private class Recorder {
        val searches = mutableListOf<SearchFilter>()
        var retries = 0
    }

    private fun ComposeUiTest.show(state: InsightsUiState, recorder: Recorder = Recorder()) = setContent {
        LatticeTheme {
            InsightsContent(state, onSpan = {}, onMetric = {}, onYear = {}, onSearch = { recorder.searches += it }, onRetry = { recorder.retries++ })
        }
    }

    @Test fun aBetterRowReadsInStyleA() = runComposeUiTest {
        show(InsightsUiState(year = 2026, view = ready()))
        onNodeWithText("Tends to go with better mood").assertExists()
        onNodeWithText("🏃 exercise").assertExists()
        onNodeWithText("about +0.6 of a face (likely +0.3 to +0.9)").assertExists()
        onNodeWithText("118 days with · 232 without").assertExists()
    }

    /** #126: a difference that holds never reads "+0.0"; the weekday cell and its description agree. */
    @Test fun aTinyDifferenceShowsTwoDecimals() = runComposeUiTest {
        val tiny = better.copy(estimate = 0.04, low = 0.01, high = 0.07)
        val tinyMonday = InsightRow(RowSubject.Weekday(DayOfWeek.MONDAY), withDays = 50, withoutDays = 300, estimate = 0.04, low = 0.01, high = 0.07)
        show(
            InsightsUiState(
                year = 2026,
                view = ready(rows = InsightRows(listOf(tiny, tinyMonday), emptyList(), emptyList(), emptyList(), weekdaysHidden = false)),
            ),
        )
        onNodeWithText("about +0.04 of a face (likely +0.01 to +0.07)").assertExists()
        onNodeWithContentDescription("Monday: about +0.04 of a face (likely +0.01 to +0.07)").performScrollTo().assertExists()
        onNodeWithText("+0.04", useUnmergedTree = true).assertExists()
    }

    /** #126: only the estimate decides; a range end near zero leaves an ordinary row at one decimal. */
    @Test fun aRangeEndNearZeroKeepsOneDecimal() = runComposeUiTest {
        val borderline = better.copy(estimate = 0.3, low = 0.02, high = 0.58)
        show(InsightsUiState(year = 2026, view = ready(rows = InsightRows(listOf(borderline), emptyList(), emptyList(), emptyList(), weekdaysHidden = false))))
        onNodeWithText("about +0.3 of a face (likely +0.0 to +0.6)").assertExists()
    }

    @Test fun tappingATrackerRowSearchesItsWithSide() = runComposeUiTest {
        val recorder = Recorder()
        show(InsightsUiState(year = 2026, view = ready()), recorder)
        onNodeWithText("🏃 exercise").performScrollTo().performClick()
        assertEquals(listOf(better.searchFilter(from, to)), recorder.searches)
    }

    /** Weekdays leave the rows for one strip: a number only where a day holds up, never tappable. */
    @Test fun weekdaysReadAsAStrip() = runComposeUiTest {
        show(InsightsUiState(year = 2026, view = ready()))
        onNodeWithText("Monday").assertDoesNotExist()
        onNodeWithText("Nothing clear yet in this span.").assertExists()
        onNodeWithText("By day of the week").performScrollTo().assertExists()
        onNodeWithContentDescription("Monday: about −0.3 of a face (likely −0.5 to −0.1)").assertExists().assertHasNoClickAction()
        onNodeWithContentDescription("Tuesday: not enough days yet").assertExists()
    }

    @Test fun energySaysEnergyAndStep() = runComposeUiTest {
        show(InsightsUiState(metric = Metric.ENERGY, year = 2026, view = ready(metric = Metric.ENERGY)))
        onNodeWithText("Tends to go with better energy").assertExists()
        onNodeWithText("Tends to go with worse energy").assertExists()
        onNodeWithText("about +0.6 of a step (likely +0.3 to +0.9)").assertExists()
    }

    /** Just after a switch to Energy, the old mood numbers still read as mood until the new view arrives. */
    @Test fun numbersReadWithTheChoicesTheyWereComputedFor() = runComposeUiTest {
        show(InsightsUiState(metric = Metric.ENERGY, year = 2026, view = ready(metric = Metric.MOOD)))
        onNodeWithText("Tends to go with better mood").assertExists()
        onNodeWithText("about +0.6 of a face (likely +0.3 to +0.9)").assertExists()
        onNodeWithText("Tends to go with better energy").assertDoesNotExist()
    }

    @Test fun sectionTitlesAreHeadings() = runComposeUiTest {
        show(InsightsUiState(year = 2026, view = ready()))
        onNode(hasText("Tends to go with better mood") and isHeading()).assertExists()
        onNode(hasText("Mood by day") and isHeading()).assertExists()
    }

    @Test fun aTrackerRowSaysWhatATapDoes() = runComposeUiTest {
        show(InsightsUiState(year = 2026, view = ready()))
        onNodeWithText("🏃 exercise").assert(SemanticsMatcher("click label") { node -> clickLabel(node) == "Read these days" })
    }

    private fun clickLabel(node: SemanticsNode): String? {
        val action: AccessibilityAction<*>? = node.config.getOrNull(SemanticsActions.OnClick)
        return action?.label
    }

    @Test fun theChartsDescribeTheirData() = runComposeUiTest {
        val calendar = mapOf(LocalDate(2026, 12, 1) to Face.GOOD, LocalDate(2026, 12, 2) to Face.GOOD, LocalDate(2026, 12, 3) to Face.BAD)
        val trend = listOf(TrendPoint(LocalDate(2026, 11, 1), 0.0, -0.5, 0.5), TrendPoint(LocalDate(2026, 12, 1), 0.5, 0.0, 1.0))
        show(InsightsUiState(year = 2026, view = ready(calendar = calendar, trend = trend)))
        onNodeWithContentDescription("Mood by day, 2026: Good 2, Bad 1").assertExists()
        onNodeWithContentDescription("Average mood, by month, with the spread of days as a band. Latest: Good").assertExists()
    }

    @Test fun theNinetyDayViewExplainsWeekdays() = runComposeUiTest {
        val rows = InsightRows(listOf(better), emptyList(), emptyList(), emptyList(), weekdaysHidden = true)
        show(InsightsUiState(span = Span.D90, year = 2026, view = ready(rows, span = Span.D90)))
        onNodeWithText("Weekdays need the Year or All time view.").assertExists()
        onNodeWithText("By day of the week").assertDoesNotExist()
        onNodeWithText("Nothing clear yet in this span.").assertExists()
    }

    /** The rows that did not hold up stay folded under a count; a tap lists them, one per line. */
    @Test fun unclearAndThinRowsOpenOnTap() = runComposeUiTest {
        val rows = InsightRows(
            emptyList(),
            emptyList(),
            unclear = listOf(better.copy(withDays = 22), monday.copy(subject = RowSubject.Weekday(DayOfWeek.TUESDAY))),
            thin = listOf(ThinRow(RowSubject.Tracker(reading, null), 9), ThinRow(RowSubject.Weekday(DayOfWeek.SUNDAY), 9)),
            weekdaysHidden = false,
        )
        show(InsightsUiState(year = 2026, view = ready(rows)))
        onNodeWithText("22 days").assertDoesNotExist()
        onNodeWithText("📖 reading").assertDoesNotExist()
        onNodeWithText("No clear difference · 1").performScrollTo().performClick()
        onNodeWithText("🏃 exercise").assertExists()
        onNodeWithText("22 days").assertExists()
        onNodeWithText("Not enough days yet · 1").performScrollTo().performClick()
        onNodeWithText("📖 reading").assertExists()
        onNodeWithText("9 of 14").assertExists()
        onNodeWithText("Tuesday").assertDoesNotExist()
        onNodeWithText("Sunday").assertDoesNotExist()
    }

    /** The year arrows, the folds' chevrons and the caveat's ℹ️ are icons (#123); the spoken labels stay. */
    @Test fun theControlsAreIcons() = runComposeUiTest {
        val rows = InsightRows(emptyList(), emptyList(), unclear = listOf(better.copy(withDays = 22)), thin = emptyList(), weekdaysHidden = false)
        show(InsightsUiState(year = 2026, view = ready(rows)))
        onNodeWithContentDescription("Previous year").assertExists()
        onNodeWithContentDescription("Next year").assertExists()
        onNodeWithText("No clear difference · 1").assert(
            SemanticsMatcher("click label is Show them") {
                it.config.getOrNull(SemanticsActions.OnClick)?.label ==
                    "Show them"
            },
        )
        for (glyph in listOf("‹", "›", "⌄", "ℹ️")) {
            assertEquals(0, onAllNodesWithText(glyph, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size, glyph)
        }
    }

    @Test fun anEmptyListSaysNone() = runComposeUiTest {
        show(InsightsUiState(year = 2026, view = ready(InsightRows(listOf(better), emptyList(), emptyList(), emptyList(), weekdaysHidden = false))))
        onNodeWithText("No clear difference: none").assertExists().assertHasNoClickAction()
        onNodeWithText("Not enough days yet: none").assertExists().assertHasNoClickAction()
    }

    /** The caveat is read before the claims: it sits above the first row. */
    @Test fun theCaveatComesBeforeTheRows() = runComposeUiTest {
        show(InsightsUiState(year = 2026, view = ready()))
        val caveat = onNodeWithText(FOOTNOTE).fetchSemanticsNode().boundsInRoot.top
        val firstTitle = onNodeWithText("Tends to go with better mood").fetchSemanticsNode().boundsInRoot.top
        assertTrue(caveat < firstTitle, "caveat at $caveat, rows at $firstTitle")
    }

    @Test fun theFootnoteReadsWordForWord() = runComposeUiTest {
        show(InsightsUiState(year = 2026, view = ready()))
        onNodeWithText(FOOTNOTE).assertExists()
    }

    @Test fun emptyAndFailedStatesRead() = runComposeUiTest {
        val recorder = Recorder()
        var state by mutableStateOf(InsightsUiState(year = 2026, view = InsightsView.Empty))
        setContent {
            LatticeTheme { InsightsContent(state, {}, {}, {}, {}, onRetry = { recorder.retries++ }) }
        }
        onNodeWithText("Check in for a few weeks and Insights will start to fill in.").assertExists()
        state = state.copy(view = InsightsView.Failed)
        onNodeWithText("Couldn't load insights.").assertExists()
        onNodeWithText("Try again").performClick()
        assertEquals(1, recorder.retries)
    }
}
