package com.lattice.core.ui.components.face

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.ui.theme.LocalMoodFaceStyle

/**
 * [face] in the current style, [size] square. Decorative: it has no semantics of its own, so the
 * caller names the mood in words beside it. [progress] opens the mouth, 0 flat to 1 finished
 * (Emoji ignores it). This is the only way a screen shows a mood face.
 */
@Composable
fun MoodFace(
    face: Face,
    size: Dp,
    modifier: Modifier = Modifier,
    progress: Float = 1f,
    style: MoodFaceStyle = LocalMoodFaceStyle.current,
) {
    Box(modifier.size(size)) {
        style.art.Draw(face, size, progress.coerceIn(0f, 1f))
    }
}
