package com.lattice.features.journal.entry

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertTrue

class MoodGridColorsTest {
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun theAxesStandOutFromTheGridUnderEveryScheme() {
        // The dynamic dark scheme measured on a test phone gave outlineVariant and surfaceVariant the same colour (#91).
        val measured = Color(64, 72, 77)
        val schemes = mapOf(
            "light" to lightColorScheme(),
            "dark" to darkColorScheme(),
            "dynamic dark, outlineVariant = surfaceVariant" to darkColorScheme(surfaceVariant = measured, outlineVariant = measured),
        )
        for ((name, scheme) in schemes) {
            val ratio = contrast(scheme.moodGridLines(), scheme.surfaceVariant)
            assertTrue(ratio >= 2.5f, "$name: axis contrast $ratio")
        }
    }
}
