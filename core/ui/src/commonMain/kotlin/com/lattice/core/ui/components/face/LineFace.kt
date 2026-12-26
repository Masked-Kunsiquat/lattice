package com.lattice.core.ui.components.face

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.unit.Dp
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.theme.LocalMoodFaceColors

/** A circle with a light tint and a thick outline, its features drawn in the mood's own color. */
internal object LineFace : MoodFaceArt {
    override val carriesColor = true

    @Composable
    override fun Draw(face: Face, size: Dp, progress: Float) {
        val colors = LocalMoodFaceColors.current
        val line = colors.line(face)
        val body = colors.lineBody(face)
        Canvas(Modifier.size(size)) {
            inUnits {
                drawCircle(body, radius = 45f, center = Offset(50f, 50f), style = Fill)
                drawCircle(line, radius = 45f, center = Offset(50f, 50f), style = strokeOf(edgeWidth(5f)))
                drawBlush(face, colors.blush, 0.55f)
                drawEyes(face, line, 6.5f)
                drawMouth(face, line, colors.blush, 6.5f, progress)
            }
        }
    }
}
