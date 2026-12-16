package com.lattice.features.journal.entry

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.mood.Mood
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The grid names its quadrants, and the words never get in the way of a tap. */
@OptIn(ExperimentalTestApi::class)
class MoodGridTest {
    @Test fun eachQuadrantHasItsWord() {
        assertEquals("Excited", moodQuadrant(Mood(0.5, 0.5)))
        assertEquals("Tense", moodQuadrant(Mood(-0.5, 0.5)))
        assertEquals("Down", moodQuadrant(Mood(-0.5, -0.5)))
        assertEquals("Relaxed", moodQuadrant(Mood(0.5, -0.5)))
    }

    @Test fun aMoodWithNoEnergyIsNamedBySideOnly() {
        assertEquals("pleasant", moodQuadrant(Mood(0.5, null)))
        assertEquals("unpleasant", moodQuadrant(Mood(-0.5, null)))
    }

    @Test fun talkBackHearsTheAxesUntilSetAndThenTheQuadrant() {
        assertEquals("Mood grid, not set. Across: unpleasant to pleasant. Up: calm to energetic.", moodGridDescription(null))
        assertEquals("Mood grid, set: Relaxed", moodGridDescription(Mood(0.4, -0.7)))
    }

    @Test fun aTapOnACornerWordSetsThatQuadrant() = runComposeUiTest {
        val moods = mutableListOf<Mood>()
        setContent { LatticeTheme { MoodGrid(mood = null, onChange = { moods += it }) } }
        val grid = onNodeWithContentDescription("Mood grid", substring = true)
        // Where "Excited" and "Down" are drawn.
        grid.performTouchInput { click(percentOffset(0.95f, 0.06f)) }
        grid.performTouchInput { click(percentOffset(0.05f, 0.94f)) }
        assertEquals(listOf("Excited", "Down"), moods.map(::moodQuadrant), moods.toString())
        assertTrue(moods.all { it.energy != null })
    }
}
