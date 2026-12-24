package com.lattice.core.ui.theme

import androidx.compose.ui.graphics.Color
import com.lattice.core.data.mood.Face
import kotlin.test.Test
import kotlin.test.assertTrue

/** The drawn faces stay readable in both Lattice schemes (#132): at least 3:1 (WCAG non-text). */
class MoodFaceColorsTest {
    private class Scheme(
        val name: String,
        val mood: MoodColors,
        val faces: MoodFaceColors,
        val background: Color,
        val variant: Color,
    )

    private val schemes = listOf(
        Scheme("dark", darkMoodColors, darkMoodFaceColors, latticeBackgroundDark, latticeSurfaceVariantDark),
        Scheme("light", lightMoodColors, lightMoodFaceColors, latticeBackgroundLight, latticeSurfaceVariantLight),
    )

    private fun check(what: String, scheme: Scheme, face: Face, a: Color, b: Color) {
        val c = contrast(a, b)
        assertTrue(c >= 3.0, "${scheme.name} $face $what is only $c:1")
    }

    @Test fun featuresStandOutOnTheFace() {
        for (s in schemes) for (f in Face.entries) check("ink on its body", s, f, s.faces.ink(f), s.mood.of(f))
    }

    @Test fun edgesStandOutOnTheBackgroundAndTheVariantSurface() {
        for (s in schemes) for (f in Face.entries) {
            check("edge on the background", s, f, s.faces.edge(f), s.background)
            check("edge on surfaceVariant", s, f, s.faces.edge(f), s.variant)
        }
    }

    @Test fun lineFacesStandOut() {
        for (s in schemes) for (f in Face.entries) {
            val line = s.faces.line(f)
            check("line on the background", s, f, line, s.background)
            check("line on surfaceVariant", s, f, line, s.variant)
            // Its own tint (16% of the line colour over the background) is what the features sit on.
            val tint = Color(
                red = line.red * 0.16f + s.background.red * 0.84f,
                green = line.green * 0.16f + s.background.green * 0.84f,
                blue = line.blue * 0.16f + s.background.blue * 0.84f,
            )
            check("line on its tint", s, f, line, tint)
        }
    }
}
