package com.lattice.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.MoodFaceStyle

/**
 * The colours the drawn mood faces add to the mood colour itself (the body is always
 * [MoodColors.of]). Lists run awful to great. Checked in `MoodFaceColorsTest`: [ink] at least 3:1 on
 * the body, [edge] and [line] at least 3:1 on the background and on `surfaceVariant`.
 */
@Immutable
class MoodFaceColors(
    /** Shapes' and Round's outline: lighter than the body in dark, darker in light. */
    private val edges: List<Color>,
    /** Eyes and mouth on the solid body. */
    private val inks: List<Color>,
    /** Line's outline and features, on its light tint. */
    private val lines: List<Color>,
    /** Blush and the open mouth's tongue. */
    val blush: Color,
) {
    fun edge(face: Face): Color = edges[face.ordinal]
    fun ink(face: Face): Color = inks[face.ordinal]
    fun line(face: Face): Color = lines[face.ordinal]
}

private val faceInk = listOf(Color(0xFFFFE1CC), Color(0xFF2A1202), Color(0xFF171D22), Color(0xFF07283A), Color(0xFF0B3246))
private val faceBlush = Color(0xFFF2917E)

val darkMoodFaceColors = MoodFaceColors(
    edges = listOf(Color(0xFFD5835A), Color(0xFFD08A48), Color(0xFFA9B2BB), Color(0xFF8ACDF0), Color(0xFFDDF3FE)),
    inks = faceInk,
    lines = listOf(Color(0xFFE08A58), Color(0xFFE39A55), Color(0xFFAEB8C1), Color(0xFF5CB8E8), Color(0xFFBAE6FD)),
    blush = faceBlush,
)

val lightMoodFaceColors = MoodFaceColors(
    edges = listOf(Color(0xFF5E2203), Color(0xFF93500F), Color(0xFF6E7881), Color(0xFF2C84B3), Color(0xFF2F83AD)),
    inks = faceInk,
    lines = listOf(Color(0xFF7A2E05), Color(0xFF9A4F0E), Color(0xFF5A646D), Color(0xFF1F6E9C), Color(0xFF1787B8)),
    blush = faceBlush,
)

/** The face colours of the current [LatticeTheme]. */
val LocalMoodFaceColors = staticCompositionLocalOf { darkMoodFaceColors }

/** How the mood faces are drawn, as chosen in Settings. */
val LocalMoodFaceStyle = staticCompositionLocalOf { MoodFaceStyle.DEFAULT }
