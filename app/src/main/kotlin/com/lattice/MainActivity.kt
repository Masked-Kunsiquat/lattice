package com.lattice

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lattice.shared.App
import com.lattice.shared.AppShortcut
import com.lattice.shared.ShortcutRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The action of the "Check in" launcher shortcut (see res/xml/shortcuts.xml). */
const val ACTION_CHECK_IN = "com.lattice.shortcut.CHECK_IN"

/** Single-activity entry point. Hosts the shared [App] and routes launcher shortcuts into it. */
class MainActivity : ComponentActivity() {

    // Each delivery is a new ShortcutRequest, so tapping the shortcut twice routes twice.
    private val _pendingShortcut = MutableStateFlow<ShortcutRequest?>(null)
    private val pendingShortcut = _pendingShortcut.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only on a fresh start, so rotation doesn't re-navigate.
        if (savedInstanceState == null) _pendingShortcut.value = intent.toShortcut()
        enableEdgeToEdge()
        setContent {
            App(
                pendingShortcut = pendingShortcut,
                onShortcutConsumed = { _pendingShortcut.value = null },
            )
        }
    }

    // The activity is singleTop: a shortcut tapped while running arrives here.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        _pendingShortcut.value = intent.toShortcut()
    }

    private fun Intent.toShortcut(): ShortcutRequest? =
        if (action == ACTION_CHECK_IN) ShortcutRequest(AppShortcut.CHECK_IN) else null
}
