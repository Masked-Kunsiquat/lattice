package com.lattice.features.journal.timeline.composer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.MomentLine
import com.lattice.core.ui.components.MomentUi
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDateTime

/** The lighter save moment above the composer: a short true line, and the once-only reminder offer as a card (#129). */
@OptIn(ExperimentalTestApi::class)
class ComposerMomentTest {
    private fun moment(line: MomentLine?, offer: Boolean) =
        MomentUi(Face.GOOD, null, LocalDateTime(2026, 12, 16, 20, 15), line, offer)

    private val week = MomentLine.ThisWeek(EntryKind.ENTRY, 3)

    @Test fun theLineShowsThenGoes() = runComposeUiTest {
        var shown = 0
        mainClock.autoAdvance = false
        setContent { LatticeTheme { ComposerMoment(moment(week, false), null, onShown = { shown++ }, onRemindMe = {}, onNotNow = {}) } }
        onNodeWithText("3 entries this week").assertIsDisplayed()
        assertEquals(0, shown)
        mainClock.advanceTimeBy(COMPOSER_LINE_MS + 200)
        onNodeWithText("3 entries this week").assertDoesNotExist()
        assertEquals(1, shown)
    }

    @Test fun theLineIsAnnounced() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent { LatticeTheme { ComposerMoment(moment(week, false), null, onShown = {}, onRemindMe = {}, onNotNow = {}) } }
        val node = onNodeWithText("3 entries this week").fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, node.config[SemanticsProperties.LiveRegion])
    }

    @Test fun noLineShowsNothingAndFinishes() = runComposeUiTest {
        var shown = 0
        mainClock.autoAdvance = false
        setContent { LatticeTheme { ComposerMoment(moment(null, false), null, onShown = { shown++ }, onRemindMe = {}, onNotNow = {}) } }
        mainClock.advanceTimeBy(100)
        onNodeWithText("Want a nudge around this time tomorrow?").assertDoesNotExist()
        assertEquals(1, shown)
    }

    @Test fun theOfferStaysUntilAnswered() = runComposeUiTest {
        val calls = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme {
                ComposerMoment(moment(null, true), null, onShown = { calls += "shown" }, onRemindMe = { calls += "remind" }, onNotNow = { calls += "not now" })
            }
        }
        mainClock.advanceTimeBy(10_000)
        onNodeWithText("Want a nudge around this time tomorrow?").assertIsDisplayed()
        assertEquals(emptyList(), calls)
        onNodeWithText("Remind me").performClick()
        mainClock.advanceTimeBy(100)
        assertEquals(listOf("remind", "shown"), calls)
    }

    @Test fun notNowIsAnsweredOnce() = runComposeUiTest {
        val calls = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme {
                ComposerMoment(moment(null, true), null, onShown = { calls += "shown" }, onRemindMe = { calls += "remind" }, onNotNow = { calls += "not now" })
            }
        }
        onNodeWithText("Not now").performClick()
        mainClock.advanceTimeBy(100)
        assertEquals(listOf("not now", "shown"), calls)
    }

    @Test fun swipingTheOfferAwayIsNotNow() = runComposeUiTest {
        val calls = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme {
                ComposerMoment(moment(null, true), null, onShown = { calls += "shown" }, onRemindMe = { calls += "remind" }, onNotNow = { calls += "not now" })
            }
        }
        onNodeWithTag("moment-offer").performTouchInput { swipeRight() }
        mainClock.advanceTimeBy(1_000)
        assertEquals(listOf("not now", "shown"), calls)
    }

    @Test fun theMomentWaitsForItsRowThenFallsBack() = runComposeUiTest {
        var listed by mutableStateOf(false)
        var ready = false
        mainClock.autoAdvance = false
        setContent { ready = rememberMomentReady(7L, listed) }
        mainClock.advanceTimeBy(1_000)
        assertEquals(false, ready)
        listed = true
        mainClock.advanceTimeBy(100)
        assertEquals(true, ready)
    }

    @Test fun theMomentIsReadyAfterTheWaitWithoutItsRow() = runComposeUiTest {
        var ready = true
        mainClock.autoAdvance = false
        setContent { ready = rememberMomentReady(7L, false) }
        mainClock.advanceTimeBy(MOMENT_ROW_WAIT_MS - 500)
        assertEquals(false, ready)
        mainClock.advanceTimeBy(1_000)
        assertEquals(true, ready)
    }

    @Test fun aMomentWithNoRowToWaitForIsReadyAtOnce() = runComposeUiTest {
        var ready = false
        setContent { ready = rememberMomentReady(null, false) }
        waitForIdle()
        assertEquals(true, ready)
    }

    /** A drag past the middle is not an answer until it is let go: it can still be dragged back. */
    @Test fun anUnfinishedDragIsNotAnAnswer() = runComposeUiTest {
        val calls = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme {
                ComposerMoment(moment(null, true), null, onShown = { calls += "shown" }, onRemindMe = { calls += "remind" }, onNotNow = { calls += "not now" })
            }
        }
        onNodeWithTag("moment-offer").performTouchInput {
            down(center)
            moveBy(Offset(width * 0.7f, 0f))
        }
        mainClock.advanceTimeBy(1_000)
        assertEquals(emptyList(), calls)
        onNodeWithTag("moment-offer").assertExists()
        onNodeWithTag("moment-offer").performTouchInput { up() }
        mainClock.advanceTimeBy(1_000)
        assertEquals(listOf("not now", "shown"), calls)
    }
}
