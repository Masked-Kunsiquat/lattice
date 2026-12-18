package com.lattice.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.lattice.core.data.mood.Face

/**
 * The five mood faces and "No check-in" as colours (Insights' calendar, #58): blue for good,
 * orange for bad. Every pair differs in lightness as well as hue (`MoodColorsTest`), so the
 * calendar still reads without colour vision.
 */
@Immutable
data class MoodColors(
    val awful: Color,
    val bad: Color,
    val meh: Color,
    val good: Color,
    val great: Color,
    val none: Color,
    /** "Good" for lines and bars on the screen's background (at least 3:1); [good] stays the cell colour. */
    val goodInk: Color,
) {
    fun of(face: Face): Color = when (face) {
        Face.AWFUL -> awful
        Face.BAD -> bad
        Face.MEH -> meh
        Face.GOOD -> good
        Face.GREAT -> great
    }
}

val darkMoodColors = MoodColors(
    awful = Color(0xFF7A2E05),
    bad = Color(0xFFB8641A),
    meh = Color(0xFF8A949E),
    good = Color(0xFF5CB8E8),
    great = Color(0xFFBAE6FD),
    none = Color(0xFF1B242D),
    goodInk = Color(0xFF5CB8E8),
)

/** The faces are the same as in the dark theme; "No check-in" and the ink change with the background. */
val lightMoodColors = darkMoodColors.copy(none = Color(0xFFD3C4B7), goodInk = Color(0xFF1F6E9C))

/** The mood colours of the current [LatticeTheme]. */
val LocalMoodColors = staticCompositionLocalOf { darkMoodColors }
