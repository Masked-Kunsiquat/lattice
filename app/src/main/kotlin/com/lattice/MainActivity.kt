package com.lattice

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.lattice.backup.BackupFolderStore
import com.lattice.backup.BackupScheduler
import com.lattice.backup.phoneBackupNote
import com.lattice.core.data.db.DatabaseKeyStore
import com.lattice.core.data.db.LATTICE_DATABASE_NAME
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.checkOpens
import com.lattice.core.data.db.closeAndReset
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.data.photos.PhotoKeyStore
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.data.DocumentIo
import com.lattice.data.PhotoPickerIo
import com.lattice.debug.SampleDataHook
import com.lattice.features.settings.PhoneBackup
import com.lattice.recovery.KeyLostScreen
import com.lattice.recovery.LostDatabaseRecovery
import com.lattice.recovery.isUnopenableDatabase
import com.lattice.reminders.AndroidNotificationAccess
import com.lattice.reminders.ReminderScheduler
import com.lattice.reminders.ReminderStore
import com.lattice.shared.App
import com.lattice.shared.AppShortcut
import com.lattice.shared.ShortcutRequest
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.get
import org.koin.android.ext.android.getKoin

/** The action of the "Check in" launcher shortcut (see res/xml/shortcuts.xml). */
const val ACTION_CHECK_IN = "com.lattice.shortcut.CHECK_IN"

/** The digest notification's tap: opens the people Today list. */
const val ACTION_OPEN_TODAY = "com.lattice.action.OPEN_TODAY"

private const val TAG = "MainActivity"

/** Saved-state key for a shortcut [App] has not consumed yet. */
private const val KEY_PENDING_SHORTCUT = "pending_shortcut"

/** The debug seeder's length without `--ei sample_days`: 8 weeks. */
private const val DEFAULT_SAMPLE_DAYS = 56

/** Single-activity entry point. Hosts the shared [App] and routes launcher shortcuts into it. */
class MainActivity : ComponentActivity() {

    // Each delivery is a new ShortcutRequest, so tapping the shortcut twice routes twice.
    private val _pendingShortcut = MutableStateFlow<ShortcutRequest?>(null)
    private val pendingShortcut = _pendingShortcut.asStateFlow()

    // Built in onCreate: SAF launchers must be registered before the activity starts, and the
    // application context does not exist yet while fields initialise.
    private lateinit var documentIo: DocumentIo
    private lateinit var photoPickerIo: PhotoPickerIo
    private lateinit var notificationAccess: AndroidNotificationAccess

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        documentIo = DocumentIo(this, get(), get())
        // The inbox is a process-wide single: it keeps a result that arrives while the activity is recreated.
        photoPickerIo = PhotoPickerIo(this, get())
        notificationAccess = AndroidNotificationAccess(this)
        // Only on a fresh start, so rotation doesn't re-navigate; a shortcut not yet consumed (the
        // activity was recreated while the database opened) comes back from the saved state.
        _pendingShortcut.value = if (savedInstanceState == null) {
            intent.toShortcut()
        } else {
            savedInstanceState.getString(KEY_PENDING_SHORTCUT)
                ?.let { name -> AppShortcut.entries.firstOrNull { it.name == name } }
                ?.let(::ShortcutRequest)
        }
        enableEdgeToEdge()
        // A plain surface while the database opens: the Keystore unwrap and SQLCipher's key
        // derivation (and on first launch, creation and seeding) must not hold the main thread.
        setContent { LatticeTheme { Surface(Modifier.fillMaxSize()) {} } }
        val freshStart = savedInstanceState == null
        lifecycleScope.launch {
            // The mood face style is read in the same wait, so the first draw already has it.
            val (unopenable, moodFaces) = withContext(Dispatchers.IO) { databaseUnopenable() to storedMoodFaces() }
            // And whether a backup came along from another phone: it is the first thing to ask about. App
            // remembers that it asked, so an activity recreated during this wait still does.
            val backupArrived = !unopenable && backupArrived()
            if (unopenable) {
                keyLost = true
                setContent { KeyLostScreen(onTryAgain = ::restartProcess, onStartFresh = ::startFresh) }
                return@launch
            }
            // Same as the shortcut: a recreated activity gets the launch intent again, and must not
            // repeat a debug command (another digest, another backup).
            if (freshStart) runDebugHooks(intent)
            setContent {
                App(
                    pendingShortcut = pendingShortcut,
                    onShortcutConsumed = { _pendingShortcut.value = null },
                    documents = documentIo.actions,
                    photoPicker = photoPickerIo.picker,
                    onImportCompleted = ::restartAfterImport,
                    notifications = notificationAccess,
                    initialMoodFaces = moodFaces,
                    backupArrived = backupArrived,
                )
            }
            ready = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Cleared by onShortcutConsumed, so a consumed shortcut is never replayed.
        _pendingShortcut.value?.let { outState.putString(KEY_PENDING_SHORTCUT, it.shortcut.name) }
    }

    // The activity is singleTop: a shortcut tapped while running arrives here.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (keyLost) return
        // While the database is still opening, App() picks the shortcut up when it appears; debug
        // commands need the database, so they only run once it is open.
        _pendingShortcut.value = intent.toShortcut()
        if (ready) runDebugHooks(intent)
    }

    /** The stored mood face style; the default if it can't be read, which must never stop the app opening. */
    private suspend fun storedMoodFaces(): MoodFaceStyle =
        try {
            get<AppearanceSettings>().moodFaces.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MoodFaceStyle.DEFAULT
        }

    /** Whether a backup Android brought along still waits for an answer; no if that can't be read. */
    private suspend fun backupArrived(): Boolean =
        try {
            get<PhoneBackup>().run {
                refresh()
                state.value?.asks == true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not look for a backup from another phone", e)
            false
        }

    private var keyLost = false

    /** True once the database is open and [App] is shown. */
    private var ready = false

    /**
     * Opens the database (off the main thread, before [App] is shown), so a lost key (the database came over in a device transfer
     * or restore, its key did not) or a key that does not match the database shows [KeyLostScreen]
     * instead of crashing in the first `koinViewModel()`, on every start. Koin wraps the failure in
     * InstanceCreationException; [isUnopenableDatabase] searches the cause chain. Any other failure
     * is rethrown unchanged.
     */
    private fun databaseUnopenable(): Boolean {
        try {
            get<LatticeDatabase>() // Koin builds it; reading the key happens here
            LatticeDatabase.checkOpens(applicationContext) // the same singleton; the app context, so a slow open never holds this activity
            return false
        } catch (e: Exception) {
            if (!e.isUnopenableDatabase()) throw e
            Log.w(TAG, "database cannot be opened with this device's key; showing the recovery screen", e)
            return true
        }
    }

    /** "Start fresh": moves the old database and key files aside (never deletes them), restarts. */
    private fun startFresh(): Boolean {
        return try {
            // The encrypted backup kept for Android may be the way back: ask about it, and keep it until then.
            // First, and only on if it worked: the journal that comes next is empty, and would take its place.
            Files.deleteIfExists(phoneBackupNote(noBackupFilesDir).toPath())
            // The same for the backups in the folder: the daily one keeps only seven.
            runBlocking { get<BackupFolderStore>().stopAfterJournalLost() }
            LatticeDatabase.closeAndReset()
            LostDatabaseRecovery(
                dropUnusableWrappingKey = {
                    // Independent: one failing must not skip the other.
                    runCatching { DatabaseKeyStore.dropWrappingKeyIfUnusable() }
                        .onFailure { Log.w(TAG, "could not check the database wrapping key", it) }
                    runCatching { PhotoKeyStore.dropWrappingKeyIfUnusable() }
                        .onFailure { Log.w(TAG, "could not check the photo wrapping key", it) }
                },
            ).startFresh(
                dbFile = getDatabasePath(LATTICE_DATABASE_NAME),
                keyFile = DatabaseKeyStore.keyFile(this),
                photoDir = File(filesDir, "photos"),
                photoKeyFile = PhotoKeyStore.keyFile(this),
                nowMillis = get<AppClock>().now().toEpochMilliseconds(),
            )
            restartProcess()
            true
        } catch (e: Exception) {
            Log.w(TAG, "start fresh failed", e)
            false
        }
    }

    /**
     * Debug builds only:
     * - `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez backup_now true` runs the backup once,
     *   and makes the files Android carries.
     * - `... --ez digest_now true` forgets today's digest and runs the digest worker now (it still
     *   needs the digest on, notifications allowed and something to say).
     * - `... --ez sample_data true` fills an empty journal with 8 weeks of invented history, then
     *   restarts; on a journal with any entry or person it only says so. `--ei sample_days N` (7..3650)
     *   makes it N days long, for example 1400 to time Insights' All time view.
     */
    private fun runDebugHooks(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.getBooleanExtra("backup_now", false)) {
            get<BackupScheduler>().runOnceNow()
            get<BackupScheduler>().runPhoneBackupNow()
        }
        if (intent.getBooleanExtra("digest_now", false)) {
            val store = get<ReminderStore>()
            val scheduler = get<ReminderScheduler>()
            lifecycleScope.launch {
                store.clearLastDigestOn()
                scheduler.runDigestNow()
            }
        }
        if (intent.getBooleanExtra("sample_data", false)) {
            val days = intent.getIntExtra("sample_days", DEFAULT_SAMPLE_DAYS).coerceIn(7, 3650)
            getKoin().getOrNull<SampleDataHook>()?.start(days)
        }
    }

    /**
     * Called once an import has replaced the data (in place, in one transaction). Recreating the
     * activity is NOT enough: ViewModels and Koin's process singletons (the [LatticeDatabase], its
     * DAOs, every repository) hold stale state, and after [closeAndReset] they point at the closed
     * instance. So this closes the database and restarts the process.
     */
    private fun restartAfterImport() {
        LatticeDatabase.closeAndReset()
        restartProcess()
    }

    private fun restartProcess() = restartProcess(this)

    private fun Intent.toShortcut(): ShortcutRequest? = when (action) {
        ACTION_CHECK_IN -> ShortcutRequest(AppShortcut.CHECK_IN)
        ACTION_OPEN_TODAY -> ShortcutRequest(AppShortcut.TODAY)
        else -> null
    }
}

/** Relaunches the app in a fresh task and kills this process: the next one builds a new database instance and Koin graph. */
internal fun restartProcess(context: android.content.Context) {
    val relaunch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    if (relaunch != null) context.startActivity(relaunch)
    android.os.Process.killProcess(android.os.Process.myPid())
}
