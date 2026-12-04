package com.lattice

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.closeAndReset
import com.lattice.data.DocumentIo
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

    // Built in onCreate: SAF launchers must be registered before the activity starts, and the
    // application context does not exist yet while fields initialise.
    private lateinit var documentIo: DocumentIo

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        documentIo = DocumentIo(this)
        // Only on a fresh start, so rotation doesn't re-navigate.
        if (savedInstanceState == null) _pendingShortcut.value = intent.toShortcut()
        enableEdgeToEdge()
        setContent {
            App(
                pendingShortcut = pendingShortcut,
                onShortcutConsumed = { _pendingShortcut.value = null },
                documents = documentIo.actions,
                onImportCompleted = ::restartAfterImport,
            )
        }
    }

    // The activity is singleTop: a shortcut tapped while running arrives here.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        _pendingShortcut.value = intent.toShortcut()
    }

    /**
     * Called once an import has replaced the database. Recreating the activity is NOT enough: Koin
     * holds the [LatticeDatabase], its DAOs and every repository as process singletons, and after
     * [closeAndReset] they all point at the closed instance. So, as hangr's restore does, this
     * closes the database, relaunches the app in a fresh task and kills the process; the next
     * process builds a new database instance and a new Koin graph.
     */
    private fun restartAfterImport() {
        LatticeDatabase.closeAndReset()
        val relaunch = packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (relaunch != null) startActivity(relaunch)
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    private fun Intent.toShortcut(): ShortcutRequest? =
        if (action == ACTION_CHECK_IN) ShortcutRequest(AppShortcut.CHECK_IN) else null
}
