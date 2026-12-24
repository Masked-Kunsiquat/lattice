package com.lattice.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.lattice.core.data.mood.MoodFaceStyle

/**
 * Root Material 3 theme. Dark-first: the dark scheme is the reference design. Where the platform
 * has dynamic color (Android 12+) and [dynamicColor] is true, the wallpaper-derived scheme wins;
 * otherwise the single Lattice accent scheme applies.
 */
@Composable
fun LatticeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    moodFaces: MoodFaceStyle = MoodFaceStyle.DEFAULT,
    content: @Composable () -> Unit,
) {
    val colorScheme = (if (dynamicColor) platformDynamicColorScheme(darkTheme) else null)
        ?: if (darkTheme) latticeDarkScheme else latticeLightScheme

    SystemBarAppearance(darkTheme)

    CompositionLocalProvider(
        LocalMoodColors provides if (darkTheme) darkMoodColors else lightMoodColors,
        LocalMoodFaceColors provides if (darkTheme) darkMoodFaceColors else lightMoodFaceColors,
        LocalMoodFaceStyle provides moodFaces,
        LocalStatusColors provides if (darkTheme) darkStatusColors else lightStatusColors,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}
