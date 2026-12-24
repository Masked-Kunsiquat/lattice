package com.lattice.core.ui.components.face

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.LocalMoodFaceColors

/** A circle in the mood colour with bold features and a little blush on the good ones. */
internal object RoundFace : MoodFaceArt {
    override val carriesColour = true

    @Composable
    override fun Draw(face: Face, size: Dp, progress: Float) {
        val colours = LocalMoodFaceColors.current
        val body = LocalMoodColors.current.of(face)
        Canvas(Modifier.size(size)) {
            drawSolidFace(face, circleBody, body, colours.edge(face), colours.ink(face), colours.blush, 0f, progress)
        }
    }
}
