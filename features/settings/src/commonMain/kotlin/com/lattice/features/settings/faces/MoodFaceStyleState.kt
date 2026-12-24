package com.lattice.features.settings.faces

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.data.settings.AppearanceSettings
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import org.koin.compose.getKoin

/**
 * The chosen mood face style, live: it starts as [initial] (read before the first draw, so the app
 * never opens in one style and flicks to another) and follows the stored choice. Where the choice
 * is not bound (a host with no settings file) it stays [initial].
 */
@Composable
fun rememberMoodFaceStyle(initial: MoodFaceStyle): MoodFaceStyle {
    val koin = getKoin()
    val flow = remember(koin) { koin.getOrNull<AppearanceSettings>()?.moodFaces?.catch { emit(initial) } ?: emptyFlow() }
    val style: State<MoodFaceStyle> = flow.collectAsState(initial)
    return style.value
}
