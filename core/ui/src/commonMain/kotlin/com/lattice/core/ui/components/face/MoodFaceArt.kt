package com.lattice.core.ui.components.face

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.MoodFaceStyle

/** One style: adding one is a new implementation, its [MoodFaceStyle] entry and its name in settings. */
internal interface MoodFaceArt {
    /** Whether the face shows its mood's colour itself; if not, callers may ring it. */
    val carriesColour: Boolean

    @Composable
    fun Draw(face: Face, size: Dp, progress: Float)
}

internal val MoodFaceStyle.art: MoodFaceArt
    get() = when (this) {
        MoodFaceStyle.SHAPES -> ShapesFace
        MoodFaceStyle.ROUND -> RoundFace
        MoodFaceStyle.LINE -> LineFace
        MoodFaceStyle.EMOJI -> EmojiFace
    }

/** Whether a face of this style shows its mood's colour itself (Emoji does not). */
val MoodFaceStyle.carriesColour: Boolean get() = art.carriesColour
