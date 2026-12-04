package com.lattice.core.data.mood

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MoodTest {
    @Test fun facesMapToFixedValence() = assertEquals(listOf(-1.0, -0.5, 0.0, 0.5, 1.0), Face.entries.map { it.valence })
    @Test fun gridClampsAndRounds() = assertEquals(Mood(1.0, -0.33), Mood.fromGrid(1.7, -0.3333))
    @Test fun nearestFace() = assertEquals(Face.GOOD, Face.nearest(0.4))
    @Test fun outOfRangeRejected() { assertFailsWith<IllegalArgumentException> { Mood(1.5, null) } }
    @Test fun negativeZeroNormalized() = assertEquals(Mood(0.0, null), Mood.fromGrid(-0.001, null))
}
