package com.lattice.core.ui.theme

import androidx.compose.ui.graphics.Color
import com.lattice.core.data.mood.Face
import kotlin.test.Test
import kotlin.test.assertEquals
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
        for (s in schemes) {
            for (f in Face.entries) {
                check("edge on the background", s, f, s.faces.edge(f), s.background)
                check("edge on surfaceVariant", s, f, s.faces.edge(f), s.variant)
            }
        }
    }

    @Test fun lineFacesStandOut() {
        for (s in schemes) {
            for (f in Face.entries) {
                val line = s.faces.line(f)
                check("line on the background", s, f, line, s.background)
                check("line on surfaceVariant", s, f, line, s.variant)
                // The features sit on the face's own inside, which is solid, so no host changes this.
                assertEquals(1f, s.faces.lineBody(f).alpha, "${s.name} $f")
                check("line on its inside", s, f, line, s.faces.lineBody(f))
            }
        }
    }
}
