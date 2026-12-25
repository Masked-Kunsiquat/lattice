package com.lattice.core.data.mood

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MoodTest {
    @Test fun facesMapToFixedValence() = assertEquals(listOf(-1.0, -0.5, 0.0, 0.5, 1.0), Face.entries.map { it.valence })

    @Test fun gridClampsAndRounds() = assertEquals(Mood(1.0, -0.33), Mood.fromGrid(1.7, -0.3333))

    @Test fun nearestFace() = assertEquals(Face.GOOD, Face.nearest(0.4))

    @Test fun aDayFaceIsTheNearestToTheMean() {
        assertEquals(Face.GOOD, Face.ofDay(0.33, 1.0))
        assertEquals(Face.MEH, Face.ofDay(0.0, 1.0)) // awful + great: a swing, not a tie
    }

    @Test fun aTieGoesToTheDaysLastMood() {
        assertEquals(Face.GREAT, Face.ofDay(0.75, 1.0)) // good then great
        assertEquals(Face.GOOD, Face.ofDay(0.75, 0.5)) // great then good
    }

    /** A mean a hair off halfway is still a tie (float noise), so the last mood decides; a real lean is not. */
    @Test fun aGridTieWithinToleranceGoesToTheLast() {
        assertEquals(Face.GOOD, Face.ofDay(0.75 + 1e-12, 0.5))
        assertEquals(Face.GREAT, Face.ofDay(0.75 - 1e-12, 1.0))
        assertEquals(Face.GREAT, Face.ofDay(0.75 + 1e-6, 0.5))
    }

    @Test fun tiesBelowMehFollowTheSameRule() {
        assertEquals(Face.AWFUL, Face.ofDay(-0.75, -1.0))
        assertEquals(Face.BAD, Face.ofDay(-0.75, -0.5))
        assertEquals(Face.MEH, Face.ofDay(-0.25, 0.0))
        assertEquals(Face.MEH, Face.ofDay(0.25, 0.0))
        assertEquals(Face.AWFUL, Face.ofDay(-0.75, -0.75))
    }

    @Test fun aLastMoodHalfwayTooRoundsDown() {
        assertEquals(Face.GOOD, Face.ofDay(0.75, 0.75))
    }

    @Test fun outOfRangeRejected() {
        assertFailsWith<IllegalArgumentException> { Mood(1.5, null) }
    }

    @Test fun negativeZeroNormalized() = assertEquals(Mood(0.0, null), Mood.fromGrid(-0.001, null))
}
