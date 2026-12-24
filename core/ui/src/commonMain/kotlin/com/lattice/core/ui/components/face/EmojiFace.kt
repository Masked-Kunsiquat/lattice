package com.lattice.core.ui.components.face

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.lattice.core.data.mood.Face

/** As before: the phone's own emoji, which each phone's font draws its own way. */
internal object EmojiFace : MoodFaceArt {
    override val carriesColour = false

    @Composable
    override fun Draw(face: Face, size: Dp, progress: Float) {
        // Sized in dp, not sp: with a large font scale the glyph stays inside its box. A text measured at
        // font scale 1 has its sp equal to dp, whatever the platform's scaling curve.
        val density = LocalDensity.current
        val fontSize = (size.value * 0.8f).sp
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1f)) {
            Box(Modifier.fillMaxSize().clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                Text(face.emoji(), fontSize = fontSize, lineHeight = fontSize * 1.15f, textAlign = TextAlign.Center, softWrap = false)
            }
        }
    }

    private fun Face.emoji(): String = when (this) {
        Face.AWFUL -> "\uD83D\uDE23"
        Face.BAD -> "\uD83D\uDE41"
        Face.MEH -> "\uD83D\uDE10"
        Face.GOOD -> "\uD83D\uDE42"
        Face.GREAT -> "\uD83D\uDE04"
    }
}
