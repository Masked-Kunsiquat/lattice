package com.lattice.features.journal.entry

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.mood.Mood
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.journal.composed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The grid names its quadrants, and the words never get in the way of a tap. */
@OptIn(ExperimentalTestApi::class)
class MoodGridTest {
    @Test fun eachQuadrantHasItsWord() {
        assertEquals("Excited", composed { moodQuadrant(Mood(0.5, 0.5)) })
        assertEquals("Tense", composed { moodQuadrant(Mood(-0.5, 0.5)) })
        assertEquals("Down", composed { moodQuadrant(Mood(-0.5, -0.5)) })
        assertEquals("Relaxed", composed { moodQuadrant(Mood(0.5, -0.5)) })
    }

    @Test fun aMoodWithNoEnergyIsNamedBySideOnly() {
        assertEquals("pleasant", composed { moodQuadrant(Mood(0.5, null)) })
        assertEquals("unpleasant", composed { moodQuadrant(Mood(-0.5, null)) })
    }

    @Test fun talkBackHearsTheAxesUntilSetAndThenTheQuadrant() {
        assertEquals("Mood grid, not set. Across: unpleasant to pleasant. Up: calm to energetic.", composed { moodGridDescription(null) })
        assertEquals("Mood grid, set: Relaxed", composed { moodGridDescription(Mood(0.4, -0.7)) })
    }

    @Test fun aTapOnACornerWordSetsThatQuadrant() = runComposeUiTest {
        val moods = mutableListOf<Mood>()
        setContent { LatticeTheme { MoodGrid(mood = null, onChange = { moods += it }) } }
        val grid = onNodeWithContentDescription("Mood grid", substring = true)
        // Where "Excited" and "Down" are drawn.
        grid.performTouchInput { click(percentOffset(0.95f, 0.06f)) }
        grid.performTouchInput { click(percentOffset(0.05f, 0.94f)) }
        assertEquals(listOf("Excited", "Down"), composed { moods.map { moodQuadrant(it) } }, moods.toString())
        assertTrue(moods.all { it.energy != null })
    }

    @Test fun inARightToLeftLayoutEachWordStaysOverTheQuadrantItNames() = runComposeUiTest {
        val moods = mutableListOf<Mood>()
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                LatticeTheme { MoodGrid(mood = null, onChange = { moods += it }) }
            }
        }
        val grid = onNodeWithContentDescription("Mood grid", substring = true)
        val mid = grid.getBoundsInRoot().let { (it.left + it.right) / 2 }
        // Pleasant is on the right in both directions: the input never mirrors, so the words must not either.
        for (word in listOf("Excited", "Relaxed")) assertTrue(onNodeWithTag("mood-corner-$word").getBoundsInRoot().left > mid, word)
        for (word in listOf("Tense", "Down")) assertTrue(onNodeWithTag("mood-corner-$word").getBoundsInRoot().right < mid, word)
        grid.performTouchInput { click(percentOffset(0.95f, 0.06f)) }
        assertEquals("Excited", composed { moodQuadrant(moods.single()) })
    }
}
