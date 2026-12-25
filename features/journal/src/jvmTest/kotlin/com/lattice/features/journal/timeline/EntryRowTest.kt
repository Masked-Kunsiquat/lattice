package com.lattice.features.journal.timeline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.model.PersonRef
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.model.TrackerUse
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.search.Highlighted
import com.lattice.core.data.tokens.RenderedToken
import com.lattice.core.data.tokens.TokenKind
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.core.ui.theme.LocalMoodColors
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalTestApi::class)
class EntryRowTest {
    private val item = TimelineItem(
        id = 1, kind = EntryKind.ENTRY, occurredAt = Instant.parse("2026-12-03T09:30:00Z"), localDate = LocalDate(2026, 12, 3),
        mood = null, text = "Walked the dog by the river", trackers = emptyList(), withPeople = emptyList(), mentioned = emptyList(),
    )

    @Test fun showsTheDateWhenAsked() = runComposeUiTest {
        setContent { LatticeTheme { EntryRow(item, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = emptyMap(), showDate = true) } }
        onNodeWithText("Thu 3 Dec 2026", substring = true).assertExists()
        onNodeWithText("09:30", substring = true).assertExists()
    }

    @Test fun theDateIsTheEntrysOwnDay() = runComposeUiTest {
        // Written late on the 3rd somewhere west of UTC: the stored day wins over the viewing zone's.
        val late = item.copy(occurredAt = Instant.parse("2026-12-04T03:00:00Z"), localDate = LocalDate(2026, 12, 3))
        setContent { LatticeTheme { EntryRow(late, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = emptyMap(), showDate = true) } }
        onNodeWithText("Thu 3 Dec 2026", substring = true).assertExists()
    }

    @Test fun withoutTheDateItShowsOnlyTheTime() = runComposeUiTest {
        setContent { LatticeTheme { EntryRow(item, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = emptyMap()) } }
        onNodeWithText("09:30").assertExists()
        onNodeWithText("Dec 2026", substring = true).assertDoesNotExist()
    }

    @Test fun highlightedTextIsMarked() = runComposeUiTest {
        val excerpt = Highlighted("…the dog by the river", listOf(5..7))
        setContent { LatticeTheme { EntryRow(item, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = emptyMap(), text = excerpt) } }
        val shown = onNodeWithText("…the dog by the river", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertEquals(listOf(5 to 8), shown.spanStyles.map { it.start to it.end })
    }

    /**
     * A match is drawn in the colour made for text on its background, over a token's own colour too: in the dark
     * scheme a token's amber on the amber highlight was 1.3:1.
     */
    @Test fun aMatchIsReadableOnItsHighlight() = runComposeUiTest {
        val excerpt = Highlighted("Noor by the river", listOf(0..3, 12..16), listOf(RenderedToken(0..3, TokenKind.PERSON)))
        var onMark = Color.Unspecified
        setContent {
            LatticeTheme(darkTheme = true) {
                onMark = MaterialTheme.colorScheme.onPrimaryContainer
                EntryRow(item, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = emptyMap(), text = excerpt)
            }
        }
        val shown = onNodeWithText("Noor by the river", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].single()
        for (at in listOf(0, 3, 12, 16)) {
            // Later spans win where they overlap: the colour shown is the last one set at that offset.
            val colour = shown.spanStyles.filter { at in it.start until it.end && it.item.color != Color.Unspecified }.last().item.color
            assertEquals(onMark, colour, "offset $at")
        }
    }

    /** The bar sits on the row's start edge: the right in a right-to-left layout, where the text makes room for it. */
    @Test fun theMoodBarIsOnTheStartEdgeRightToLeft() = runComposeUiTest {
        var bar = Color.Unspecified
        setContent {
            LatticeTheme {
                bar = LocalMoodColors.current.of(Face.GREAT)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Box(Modifier.width(300.dp)) {
                        EntryRow(item.copy(mood = Mood(1.0, null)), TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = emptyMap())
                    }
                }
            }
        }
        val m = onNodeWithTag("mood-bar", useUnmergedTree = true).captureToImage().toPixelMap()
        var left = 0
        var right = 0
        for (x in 0 until m.width) {
            for (y in 0 until m.height) {
                val p = m[x, y]
                if (abs(p.red - bar.red) < 0.02f && abs(p.green - bar.green) < 0.02f && abs(p.blue - bar.blue) < 0.02f) {
                    if (x < m.width / 2) left++ else right++
                }
            }
        }
        assertEquals(0, left, "bar pixels on the left")
        assertTrue(right > 20, "bar pixels on the right: $right")
    }

    /** The pixels of the mood bar's colour in its node: how much of the bar is drawn. */
    private fun androidx.compose.ui.test.ComposeUiTest.barPixels(bar: Color): Int {
        val m = onNodeWithTag("mood-bar", useUnmergedTree = true).captureToImage().toPixelMap()
        var n = 0
        for (x in 0 until m.width) {
            for (y in 0 until m.height) {
                val p = m[x, y]
                if (abs(p.red - bar.red) < 0.02f && abs(p.green - bar.green) < 0.02f && abs(p.blue - bar.blue) < 0.02f) n++
            }
        }
        return n
    }

    @Test fun theBarGrowsInOnceWhenAsked() = runComposeUiTest {
        var bar = Color.Unspecified
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme {
                bar = LocalMoodColors.current.of(Face.GREAT)
                EntryRow(item.copy(mood = Mood(1.0, null)), TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = emptyMap(), barGrows = true)
            }
        }
        val start = barPixels(bar)
        mainClock.advanceTimeBy(2_000)
        val end = barPixels(bar)
        assertTrue(end > 20, "full bar: $end")
        assertTrue(start < end, "the bar starts shorter ($start) than it ends ($end)")
    }

    @Test fun theBarIsFullAtOnceWhenNotAsked() = runComposeUiTest {
        var bar = Color.Unspecified
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme {
                bar = LocalMoodColors.current.of(Face.GREAT)
                EntryRow(item.copy(mood = Mood(1.0, null)), TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = emptyMap())
            }
        }
        val start = barPixels(bar)
        mainClock.advanceTimeBy(2_000)
        assertEquals(barPixels(bar), start)
    }

    private val noor = mapOf("noor" to "Noor Haddad")

    /** The chips tell a check-in apart: no "Check-in" word (#129). */
    @Test fun aCheckInShowsChipsAndNoKindWord() = runComposeUiTest {
        val checkIn = item.copy(
            kind = EntryKind.CHECKIN,
            text = "",
            trackers = listOf(TrackerUse(1, "coffee", "\u2615", 2.0, EventSource.TAP)),
            withPeople = listOf(PersonRef(7, "Jo")),
        )
        setContent { LatticeTheme { EntryRow(checkIn, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = noor) } }
        onNodeWithText("\u2615 coffee 2").assertExists()
        onNodeWithText("Jo").assertExists()
        onNodeWithText("Check-in").assertDoesNotExist()
    }

    @Test fun aTrackerChipShowsUnderscoresAsSpaces() = runComposeUiTest {
        val checkIn = item.copy(kind = EntryKind.CHECKIN, text = "", trackers = listOf(TrackerUse(1, "long_walk", "\uD83D\uDEB6", null, EventSource.TAP)))
        setContent { LatticeTheme { EntryRow(checkIn, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = noor) } }
        onNodeWithText("\uD83D\uDEB6 long walk").assertExists()
    }

    @Test fun tokensShowAsNames() = runComposeUiTest {
        setContent { LatticeTheme { EntryRow(item.copy(text = "Lunch with @noor ~office"), TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = noor) } }
        onNodeWithText("Lunch with Noor Haddad office").assertExists()
    }

    @Test fun aMoodedRowHasItsBar() = runComposeUiTest {
        setContent {
            LatticeTheme {
                Column {
                    EntryRow(item.copy(id = 1, mood = Mood(1.0, null)), TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = noor)
                    EntryRow(item.copy(id = 2, mood = null), TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = noor)
                }
            }
        }
        onAllNodesWithTag("mood-bar", useUnmergedTree = true).assertCountEquals(1)
    }

    /** A tracker written in the text already shows there: only tapped trackers become chips. */
    @Test fun aTextTrackerIsNotRepeatedAsAChip() = runComposeUiTest {
        val written = item.copy(
            text = "Tried a new recipe #cooking",
            trackers = listOf(TrackerUse(2, "cooking", "\uD83C\uDF73", null, EventSource.TEXT), TrackerUse(1, "coffee", "\u2615", 2.0, EventSource.TAP)),
        )
        setContent { LatticeTheme { EntryRow(written, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = noor) } }
        onNodeWithText("Tried a new recipe cooking").assertExists()
        onNodeWithText("\uD83C\uDF73 cooking").assertDoesNotExist()
        onNodeWithText("\u2615 coffee 2").assertExists()
    }

    /** The bar is colour only: TalkBack reads the row's mood by its face's name. */
    @Test fun theMoodIsReadAloud() = runComposeUiTest {
        setContent { LatticeTheme { EntryRow(item.copy(mood = Mood(1.0, null)), TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, names = noor) } }
        onNodeWithContentDescription("Great", useUnmergedTree = true).assertExists()
    }
}
