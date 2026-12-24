package com.lattice.core.ui.components.face

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.LocalMoodFaceColors

/** The body changes with the mood: awful a frazzled burst, bad drooping, meh a rounded square, good a circle, great a scallop. */
internal object ShapesFace : MoodFaceArt {
    override val carriesColour = true

    /** Bad's body droops, so its features sit lower. */
    private fun featureDrop(face: Face) = if (face == Face.BAD) 5f else 0f

    @Composable
    override fun Draw(face: Face, size: Dp, progress: Float) {
        val colours = LocalMoodFaceColors.current
        val body = LocalMoodColors.current.of(face)
        Canvas(Modifier.size(size)) {
            drawSolidFace(face, shapeBodies[face.ordinal], body, colours.edge(face), colours.ink(face), colours.blush, featureDrop(face), progress)
        }
    }
}

/** A solid body with an edge, then the features: what Shapes and Round share. */
internal fun DrawScope.drawSolidFace(
    face: Face,
    bodyPath: Path,
    body: Color,
    edge: Color,
    ink: Color,
    blush: Color,
    featureDrop: Float,
    progress: Float,
) = inUnits {
    drawPath(bodyPath, body, style = Fill)
    drawPath(bodyPath, edge, style = strokeOf(edgeWidth(3f)))
    withTransform({ translate(0f, featureDrop) }) {
        drawBlush(face, blush, 0.6f)
        drawEyes(face, ink, 6f)
        drawMouth(face, ink, blush, 6f, progress)
    }
}
