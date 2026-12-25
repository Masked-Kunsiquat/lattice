package com.lattice.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.MomentLine
import com.lattice.core.ui.components.face.MoodFace
import com.lattice.core.ui.theme.LatticeTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

/** Wednesday Dec 16 2026, 20:15: "Wednesday evening". */
private val TODAY = LocalDate(2026, 12, 16)
private val AT = LocalDateTime(2026, 12, 16, 20, 15)

private fun moment(
    face: Face? = Face.GOOD,
    line: MomentLine? = MomentLine.ThisWeek(EntryKind.CHECKIN, 3),
    offer: Boolean = false,
) = MomentUi(face = face, photo = null, at = AT, line = line, offer = offer)

/** The save moment (#125): built from the entry, about a second, skippable, read as one line. */
@OptIn(ExperimentalTestApi::class)
class SaveMomentTest {
    private class Calls {
        var finished = 0
        var remind = 0
        var notNow = 0
    }

    private fun androidx.compose.ui.test.ComposeUiTest.show(m: MomentUi, calls: Calls) {
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme {
                SaveMoment(m, TODAY, onFinished = { calls.finished++ }, onRemindMe = { calls.remind++ }, onNotNow = { calls.notNow++ })
            }
        }
    }

    @Test fun itReadsAsOneAnnouncement() = runComposeUiTest {
        show(moment(), Calls())
        onNodeWithContentDescription("Logged, Wednesday evening. 3 check-ins this week.").assertExists()
        onNodeWithText("Logged · Wednesday evening", useUnmergedTree = true).assertExists()
    }

    @Test fun itFinishesOnItsOwn() = runComposeUiTest {
        val calls = Calls()
        show(moment(), calls)
        mainClock.advanceTimeBy(1_100)
        assertEquals(0, calls.finished)
        mainClock.advanceTimeBy(200)
        assertEquals(1, calls.finished)
    }

    @Test fun aTapFinishesOnce() = runComposeUiTest {
        val calls = Calls()
        show(moment(), calls)
        onNodeWithTag("save-moment").performClick()
        onNodeWithTag("save-moment").performClick()
        mainClock.advanceTimeBy(2_000)
        assertEquals(1, calls.finished)
    }

    @Test fun theOfferWaits() = runComposeUiTest {
        val calls = Calls()
        show(moment(offer = true), calls)
        onNodeWithText("Want a nudge around this time tomorrow?").assertExists()
        mainClock.advanceTimeBy(5_000)
        onNodeWithTag("save-moment").performClick()
        mainClock.advanceTimeBy(100)
        assertEquals(0, calls.finished)
        onNodeWithTag("moment-not-now").performClick()
        onNodeWithTag("moment-not-now").performClick()
        mainClock.advanceTimeBy(100)
        assertEquals(1, calls.notNow)
        assertEquals(1, calls.finished)
        assertEquals(0, calls.remind)
    }

    @Test fun remindMeAnswersOnce() = runComposeUiTest {
        val calls = Calls()
        show(moment(offer = true), calls)
        onNodeWithTag("moment-remind-me").performClick()
        mainClock.advanceTimeBy(100)
        assertEquals(1, calls.remind)
        assertEquals(1, calls.finished)
    }

    @Test fun noLineStillShows() = runComposeUiTest {
        show(moment(line = null), Calls())
        onNodeWithContentDescription("Logged, Wednesday evening.").assertExists()
    }

    @Test fun eachLineReads() = runComposeUiTest {
        show(moment(line = MomentLine.Running("😴", "Sleep", 4)), Calls())
        onNodeWithText("😴 Sleep logged 4 days running", useUnmergedTree = true).assertExists()
    }

    @Test fun welcomeBackReads() = runComposeUiTest {
        show(moment(line = MomentLine.WelcomeBack(5)), Calls())
        onNodeWithText("First entry in 5 days. Welcome back", useUnmergedTree = true).assertExists()
    }

    @Test fun anEntryCountsEntries() = runComposeUiTest {
        show(moment(line = MomentLine.ThisWeek(EntryKind.ENTRY, 1)), Calls())
        onNodeWithText("1 entry this week", useUnmergedTree = true).assertExists()
    }

    @Test fun noMoodShowsTheNotebook() = runComposeUiTest {
        show(moment(face = null), Calls())
        onAllNodesWithText("\uD83D\uDCD3", useUnmergedTree = true).assertCountEquals(1)
    }

    /** Never a debt, never a judgement, never a cause (spec anti-goals, CLAUDE.md copy rule). */
    @Test fun theCopyStaysKind() {
        val xml = File("src/commonMain/composeResources/values/strings.xml").readText()
        val moment = Regex("""<(?:string|plurals) name="(?:moment|day)_[^"]*"[\s\S]*?</(?:string|plurals)>""").findAll(xml).map { it.value }.toList()
        assertTrue(moment.size >= 8, "moment strings found: ${moment.size}")
        for (s in moment) {
            for (word in listOf("causes", "makes you", "streak", "missed", "broke", "great job")) {
                assertTrue(word !in s.lowercase(), "\"$word\" in $s")
            }
        }
    }

    /** While it asks, a tap on the background reaches nothing underneath (#138 review). */
    @Test fun theOfferBlocksTheFormUnderneath() = runComposeUiTest {
        var under = 0
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().testTag("under").clickable { under++ })
                    SaveMoment(moment(offer = true), TODAY, onFinished = {}, onRemindMe = {}, onNotNow = {})
                }
            }
        }
        onNodeWithTag("save-moment").performTouchInput { click(Offset(10f, 10f)) }
        mainClock.advanceTimeBy(100)
        assertEquals(0, under)
    }

    /** TalkBack: "double tap to close" without the offer; never "disabled" while it asks (#138 review). */
    @Test fun itNeverReadsAsDisabled() = runComposeUiTest {
        var offer by mutableStateOf(false)
        mainClock.autoAdvance = false
        setContent { LatticeTheme { SaveMoment(moment(offer = offer), TODAY, onFinished = {}, onRemindMe = {}, onNotNow = {}) } }
        onNodeWithTag("save-moment").assert(SemanticsMatcher("labelled Close") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Close" })
        offer = true
        mainClock.advanceTimeBy(100)
        onNodeWithTag("save-moment").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Disabled))
        onNodeWithTag("save-moment").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
    }

    /** With TalkBack on, the moment stays as long as the system recommends, so it can be read (#138 review). */
    @Test fun itWaitsForTheAccessibilityTimeout() = runComposeUiTest {
        val calls = Calls()
        val slow = object : AccessibilityManager {
            override fun calculateRecommendedTimeoutMillis(
                originalTimeoutMillis: Long,
                containsIcons: Boolean,
                containsText: Boolean,
                containsControls: Boolean,
            ) = 5_000L
        }
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalAccessibilityManager provides slow) {
                LatticeTheme { SaveMoment(moment(), TODAY, onFinished = { calls.finished++ }, onRemindMe = {}, onNotNow = {}) }
            }
        }
        mainClock.advanceTimeBy(2_000)
        assertEquals(0, calls.finished)
        mainClock.advanceTimeBy(3_200)
        assertEquals(1, calls.finished)
    }

    /** A press that moves a little inside an offer button still answers (#140 review). */
    @Test fun aPressThatMovesInsideAButtonStillAnswers() = runComposeUiTest {
        val calls = Calls()
        mainClock.autoAdvance = false
        setContent { LatticeTheme { SaveMoment(moment(offer = true), TODAY, onFinished = {}, onRemindMe = { calls.remind++ }, onNotNow = {}) } }
        onNodeWithTag("moment-remind-me").performTouchInput {
            down(center)
            moveBy(Offset(6f, 3f))
            up()
        }
        mainClock.advanceTimeBy(100)
        assertEquals(1, calls.remind)
    }

    /** On a short window with large text, the offer scrolls so both answers stay reachable (#140 review). */
    @Test fun theOfferScrollsOnASmallScreen() = runComposeUiTest {
        val calls = Calls()
        // The offer has no timer, so the clock may run: scrolling needs it.
        setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale = 2f)) {
                LatticeTheme {
                    Box(Modifier.size(320.dp, 300.dp)) {
                        SaveMoment(moment(offer = true), TODAY, onFinished = {}, onRemindMe = { calls.remind++ }, onNotNow = {})
                    }
                }
            }
        }
        onNodeWithTag("moment-remind-me").performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, calls.remind)
    }

    /** The face as a finished 64 dp [MoodFace] on the moment's own surface, to look for in a screenshot. */
    private fun finishedFace(face: Face): ImageBitmap {
        lateinit var image: ImageBitmap
        runComposeUiTest {
            setContent {
                LatticeTheme {
                    Box(Modifier.testTag("ref").background(MaterialTheme.colorScheme.surface)) { MoodFace(face, 64.dp) }
                }
            }
            image = onNodeWithTag("ref").captureToImage()
        }
        return image
    }

    /** How much of [part] (sampled) matches [whole] at its best place around the middle, 0..1. */
    private fun bestMatch(whole: ImageBitmap, part: ImageBitmap): Double {
        val w = whole.toPixelMap()
        val p = part.toPixelMap()
        val samples = (p.height / 3 + 1) * (p.width / 3 + 1)
        var best = 0
        for (ox in (w.width / 2 - 60)..(w.width / 2 - 10)) {
            for (oy in 0..(w.height - p.height)) {
                var n = 0
                for (y in 0 until p.height step 3) for (x in 0 until p.width step 3) if (w[ox + x, oy + y] == p[x, y]) n++
                best = maxOf(best, n)
            }
        }
        return best.toDouble() / samples
    }

    /** The finished face is there, give or take an antialiased edge pixel the animation layer moves. */
    private fun showsFinished(screen: ImageBitmap, face: Face) = bestMatch(screen, finishedFace(face)) >= 0.99

    private fun androidx.compose.ui.test.ComposeUiTest.showMoment(still: Boolean) {
        mainClock.autoAdvance = false
        setContent { LatticeTheme { SaveMoment(moment(Face.GREAT), TODAY, onFinished = {}, onRemindMe = {}, onNotNow = {}, still = still) } }
    }

    /** The smile opens as the face grows in, and the face is finished once it has (#132). */
    @Test fun theFaceEndsFinished() = runComposeUiTest {
        showMoment(still = false)
        mainClock.advanceTimeBy(60)
        assertTrue(!showsFinished(onNodeWithTag("save-moment").captureToImage(), Face.GREAT), "the face starts unfinished")
        mainClock.advanceTimeBy(1_000)
        assertTrue(showsFinished(onNodeWithTag("save-moment").captureToImage(), Face.GREAT), "the face did not end finished")
    }

    @Test fun reducedMotionShowsTheFinishedFaceAtOnce() = runComposeUiTest {
        showMoment(still = true)
        assertTrue(showsFinished(onNodeWithTag("save-moment").captureToImage(), Face.GREAT), "the face is not finished at once")
    }
}
