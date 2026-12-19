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
    @Test fun aGridTieWithinToleranceGoesToTheLast() {
        assertEquals(Face.GREAT, Face.ofDay((0.5 + 1.0) / 2 + 1e-12, 0.9))
    }
    @Test fun aLastMoodHalfwayTooRoundsDown() {
        assertEquals(Face.GOOD, Face.ofDay(0.75, 0.75))
    }
    @Test fun outOfRangeRejected() { assertFailsWith<IllegalArgumentException> { Mood(1.5, null) } }
    @Test fun negativeZeroNormalized() = assertEquals(Mood(0.0, null), Mood.fromGrid(-0.001, null))
}
