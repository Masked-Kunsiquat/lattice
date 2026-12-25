package com.lattice.features.settings.trackers

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Draws an emoji picker that fills its space; [onPick] gets one emoji (#37). */
internal fun interface EmojiPicker {
    @Composable
    fun Show(onPick: (String) -> Unit, modifier: Modifier)
}

/** The platform's picker, or null where there is none (the sheet then keeps its text field). */
internal expect fun platformEmojiPicker(): EmojiPicker?
