package com.lattice.features.settings.trackers

import android.view.ContextThemeWrapper
import androidx.appcompat.R as AppCompatR
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.emoji2.emojipicker.EmojiPickerView

/**
 * AndroidX's picker (emoji2-emojipicker). It reads `?attr/colorAccent`, an AppCompat attribute,
 * which the app's own platform theme lacks, so the view is made in an AppCompat theme that is
 * light or dark by the app's own surface, not by the system setting.
 */
internal actual fun platformEmojiPicker(): EmojiPicker? = AndroidEmojiPicker

private object AndroidEmojiPicker : EmojiPicker {
    @Composable
    override fun Show(onPick: (String) -> Unit, modifier: Modifier) {
        val light = MaterialTheme.colorScheme.surface.luminance() > LIGHT_SURFACE
        val latest by rememberUpdatedState(onPick)
        val context = LocalContext.current
        // A change of light or dark makes a new view: the theme is fixed when it is created.
        androidx.compose.runtime.key(light) {
            AndroidView(
                factory = {
                    val theme = if (light) AppCompatR.style.Theme_AppCompat_Light_NoActionBar else AppCompatR.style.Theme_AppCompat_NoActionBar
                    EmojiPickerView(ContextThemeWrapper(context, theme)).apply {
                        setOnEmojiPickedListener { latest(it.emoji) }
                    }
                },
                modifier = modifier,
            )
        }
    }
}

private const val LIGHT_SURFACE = 0.5f
