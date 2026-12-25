package com.lattice.core.ui.platform

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import java.util.WeakHashMap

/** `ClipDescription.EXTRA_IS_SENSITIVE`, by its value: the constant is newer than the oldest Android we run on. */
private const val IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

/** How many [PrivateScreen]s each window shows. Effects run on the main thread only. */
private val privatePages = WeakHashMap<Window, Int>()

@Composable
actual fun PrivateScreen() {
    val view = LocalView.current
    if (view.isInEditMode) return
    DisposableEffect(view) {
        val window = (view.context as Activity).window
        // Counted: a page that is still sliding out must not uncover the one sliding in.
        privatePages[window] = (privatePages[window] ?: 0) + 1
        window.addFlags(FLAG_SECURE)
        onDispose {
            val left = (privatePages[window] ?: 1) - 1
            if (left > 0) {
                privatePages[window] = left
            } else {
                privatePages.remove(window)
                window.clearFlags(FLAG_SECURE)
            }
        }
    }
}

@Composable
actual fun rememberSecretCopy(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { text ->
            val clip = ClipData.newPlainText("", text)
            clip.description.extras = PersistableBundle().apply { putBoolean(IS_SENSITIVE, true) }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        }
    }
}
