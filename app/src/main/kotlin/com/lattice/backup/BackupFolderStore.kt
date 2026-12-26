package com.lattice.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lattice.core.data.time.AppClock
import com.lattice.features.settings.AutoBackupSettings
import com.lattice.features.settings.ReadableDeleted
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val Context.autoBackupStore by preferencesDataStore(
    name = "auto_backup",
    corruptionHandler = ReplaceFileCorruptionHandler { damagedAutoBackupSettings() },
)

private val FOLDER = stringPreferencesKey("folder_uri")
private val LAST_BACKUP = longPreferencesKey("last_backup_ms")
private val LOST = booleanPreferencesKey("folder_lost")
private val LEFT_OUT = intPreferencesKey("last_photos_left_out")
private val ENCRYPTED = booleanPreferencesKey("last_encrypted")
private val FOLDER_SET = longPreferencesKey("folder_set_ms")
private val LAST_FAILURE = longPreferencesKey("last_failure_ms")
private val FINISHED_TMP = stringPreferencesKey("finished_tmp")

/**
 * What replaces a damaged settings file. The folder in it can't be known any more, so it counts as
 * lost: the Data screen asks for it again. Empty settings would look like backups switched off, and
 * without a replacement every read and write would fail, choosing a folder included.
 */
internal fun damagedAutoBackupSettings(): Preferences = preferencesOf(LOST to true)

/** The two things [BackupFolderStore] asks of Android besides its settings file. */
internal interface BackupFolderSystem {
    /** Keeps access to [uri] across restarts. Throws SecurityException if the picker did not grant it. */
    fun takeAccess(uri: String)

    /** Gives access to [uri] back; does nothing if it is already gone. */
    fun releaseAccess(uri: String)

    /** Queues the daily job, or cancels it. */
    fun setDailyJob(on: Boolean)

    /** Runs the backup once, now. */
    fun runNow()

    /** The files in [uri]. */
    fun open(uri: String): BackupFolder<*>
}

/**
 * [AutoBackupSettings] on Android: the folder, the last success and the "lost" flag live in a small
 * DataStore. Choosing a folder takes the persistable URI permission and queues the daily job;
 * clearing it (or [markLost]) releases the permission and cancels the job.
 *
 * The folder can change while a run is still writing to the old one. So a run names the folder it
 * used, and its outcome counts only if that is still the chosen one.
 */
class BackupFolderStore internal constructor(
    private val store: DataStore<Preferences>,
    private val system: BackupFolderSystem,
    private val clock: AppClock,
) : AutoBackupSettings {
    constructor(context: Context, scheduler: BackupScheduler, clock: AppClock) :
        this(context.applicationContext.autoBackupStore, AndroidBackupFolderSystem(context.applicationContext, scheduler), clock)

    private val data: Flow<Preferences> get() = store.data

    /** Held from a folder's change to the job's, so two changes at once can't leave a folder with no job. */
    private val changes = Mutex()

    override val folderUri: Flow<String?> = data.map { it[FOLDER] }
    override val lastBackup: Flow<Instant?> = data.map { p -> p[LAST_BACKUP]?.let(Instant::fromEpochMilliseconds) }
    override val folderLost: Flow<Boolean> = data.map { it[LOST] ?: false }

    override val lastPhotosLeftOut: Flow<Int> = data.map { it[LEFT_OUT] ?: 0 }
    override val lastEncrypted: Flow<Boolean> = data.map { it[ENCRYPTED] ?: false }
    override val folderSetAt: Flow<Instant?> = data.map { p -> p[FOLDER_SET]?.let(Instant::fromEpochMilliseconds) }
    override val lastFailure: Flow<Instant?> = data.map { p -> p[LAST_FAILURE]?.let(Instant::fromEpochMilliseconds) }

    // Not cancellable: leaving the page between the two would store a folder and queue nothing.
    override suspend fun setFolder(uri: String?) = withContext(NonCancellable) {
        changes.withLock {
            // Throws if access was not granted; the caller shows it and nothing is stored.
            if (uri != null) system.takeAccess(uri)
            var previous: String? = null
            store.edit {
                previous = it[FOLDER]
                it.remove(LOST)
                it.remove(LEFT_OUT)
                it.remove(LAST_FAILURE)
                if (uri == null) {
                    it.remove(FOLDER)
                    it.remove(FOLDER_SET)
                } else {
                    it[FOLDER] = uri
                    // A new choice restarts the "backups stopped" clock.
                    it[FOLDER_SET] = clock.now().toEpochMilliseconds()
                }
            }
            previous?.takeIf { it != uri }?.let(system::releaseAccess)
            system.setDailyJob(uri != null)
        }
    }

    override suspend fun readableBackups(folder: String): Int = inFolderOfEncrypted(folder) { it.countReadable() } ?: 0

    override suspend fun deleteReadableBackups(folder: String): ReadableDeleted =
        inFolderOfEncrypted(folder) { it.deleteReadable() } ?: ReadableDeleted(0, 0)

    /**
     * Runs [work] on [folder] between two backups; null when another folder was chosen meanwhile (the
     * wait can be long), or the last backup wasn't encrypted, or lacks photos: the older ones may have them.
     */
    private suspend fun <T> inFolderOfEncrypted(folder: String, work: (BackupFolder<*>) -> T): T? = withContext(Dispatchers.IO) {
        oneAtATime.withLock {
            val now = data.first()
            if (now[FOLDER] == folder && now[ENCRYPTED] == true && (now[LEFT_OUT] ?: 0) == 0) work(system.open(folder)) else null
        }
    }

    override suspend fun backUpNow() {
        if (data.first()[FOLDER] != null) system.runNow()
    }

    /**
     * Called by the worker after a successful write to [folder]; [photosLeftOut] is how many photos
     * that run could not include, [encrypted] whether what it wrote is.
     */
    suspend fun recordSuccess(folder: String, at: Instant, photosLeftOut: Int, encrypted: Boolean) {
        store.edit {
            it.remove(FINISHED_TMP)
            if (it[FOLDER] != folder) return@edit
            it[LAST_BACKUP] = at.toEpochMilliseconds()
            it[LEFT_OUT] = photosLeftOut
            it[ENCRYPTED] = encrypted
        }
    }

    /**
     * The name of a finished backup that was never put in place, if there is one. It outlives a lost
     * or changed folder: the same folder may be chosen again, and in another the name is not there.
     */
    suspend fun finishedTmp(): String? = data.first()[FINISHED_TMP]

    /** Called by the worker once a `.tmp` is complete; [recordSuccess] clears it. */
    suspend fun recordFinishedTmp(name: String) {
        store.edit { it[FINISHED_TMP] = name }
    }

    /** Called by the worker when a run to [folder] gives up after its retries (or can never succeed); shown on the Data screen. */
    suspend fun recordFailure(folder: String, at: Instant) {
        store.edit { if (it[FOLDER] == folder) it[LAST_FAILURE] = at.toEpochMilliseconds() }
    }

    /**
     * The journal was lost and an empty one takes its place: daily backups of that would push the good ones
     * out of the folder. So it has to be chosen again, as when it is lost.
     */
    suspend fun stopAfterJournalLost() {
        data.first()[FOLDER]?.let { markLost(it) }
    }

    /** Called by the worker when [folder] is unusable: clears it, cancels the job and flags it for the Data screen. */
    suspend fun markLost(folder: String) = withContext(NonCancellable) {
        changes.withLock {
            var cleared = false
            store.edit {
                cleared = it[FOLDER] == folder
                if (!cleared) return@edit
                it.remove(FOLDER)
                it[LOST] = true
                it.remove(LEFT_OUT)
                it.remove(FOLDER_SET)
            }
            if (cleared) {
                system.releaseAccess(folder)
                system.setDailyJob(false)
            }
        }
    }
}

internal class AndroidBackupFolderSystem(private val context: Context, private val scheduler: BackupScheduler) : BackupFolderSystem {
    override fun takeAccess(uri: String) = context.contentResolver.takePersistableUriPermission(Uri.parse(uri), READ_AND_WRITE)

    override fun releaseAccess(uri: String) {
        try {
            context.contentResolver.releasePersistableUriPermission(Uri.parse(uri), READ_AND_WRITE)
        } catch (_: SecurityException) {
            // Already gone.
        }
    }

    override fun setDailyJob(on: Boolean) = if (on) scheduler.schedule() else scheduler.cancel()

    override fun runNow() = scheduler.runOnceNow()

    override fun open(uri: String): BackupFolder<*> = SafFolder(context.contentResolver, Uri.parse(uri))

    private companion object {
        const val READ_AND_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
