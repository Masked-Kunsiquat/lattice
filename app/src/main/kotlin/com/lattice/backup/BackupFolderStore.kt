package com.lattice.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lattice.features.settings.AutoBackupSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.lattice.core.data.time.AppClock
import kotlin.time.Instant

private val Context.autoBackupStore by preferencesDataStore(
    name = "auto_backup",
    corruptionHandler = ReplaceFileCorruptionHandler { damagedAutoBackupSettings() },
)

private val FOLDER = stringPreferencesKey("folder_uri")
private val LAST_BACKUP = longPreferencesKey("last_backup_ms")
private val LOST = booleanPreferencesKey("folder_lost")
private val LEFT_OUT = intPreferencesKey("last_photos_left_out")
private val FOLDER_SET = longPreferencesKey("folder_set_ms")
private val LAST_FAILURE = longPreferencesKey("last_failure_ms")
private val FINISHED_TMP = stringPreferencesKey("finished_tmp")

/**
 * What replaces a damaged settings file. The folder in it can't be known any more, so it counts as
 * lost: the Data screen asks for it again. Empty settings would look like backups switched off, and
 * without a replacement every read and write would fail, choosing a folder included.
 */
internal fun damagedAutoBackupSettings(): Preferences = preferencesOf(LOST to true)

/**
 * [AutoBackupSettings] on Android: the folder, the last success and the "lost" flag live in a small
 * DataStore. Choosing a folder takes the persistable URI permission and queues the daily job;
 * clearing it (or [markLost]) releases the permission and cancels the job.
 */
class BackupFolderStore(
    context: Context,
    private val scheduler: BackupScheduler,
    private val clock: AppClock,
) : AutoBackupSettings {
    private val context = context.applicationContext
    private val data: Flow<Preferences> get() = context.autoBackupStore.data

    override val folderUri: Flow<String?> = data.map { it[FOLDER] }
    override val lastBackup: Flow<Instant?> = data.map { p -> p[LAST_BACKUP]?.let(Instant::fromEpochMilliseconds) }
    override val folderLost: Flow<Boolean> = data.map { it[LOST] ?: false }

    override val lastPhotosLeftOut: Flow<Int> = data.map { it[LEFT_OUT] ?: 0 }
    override val folderSetAt: Flow<Instant?> = data.map { p -> p[FOLDER_SET]?.let(Instant::fromEpochMilliseconds) }
    override val lastFailure: Flow<Instant?> = data.map { p -> p[LAST_FAILURE]?.let(Instant::fromEpochMilliseconds) }

    override suspend fun setFolder(uri: String?) {
        val previous = folderUri.first()
        if (uri == null) {
            previous?.let(::release)
            context.autoBackupStore.edit {
                it.remove(FOLDER); it.remove(LOST); it.remove(LEFT_OUT); it.remove(FOLDER_SET); it.remove(LAST_FAILURE)
            }
            scheduler.cancel()
            return
        }
        // Throws SecurityException if the picker did not grant a persistable permission; the
        // caller shows it and nothing is stored.
        context.contentResolver.takePersistableUriPermission(
            Uri.parse(uri),
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        if (previous != null && previous != uri) release(previous)
        context.autoBackupStore.edit {
            it[FOLDER] = uri; it.remove(LOST); it.remove(LEFT_OUT); it.remove(LAST_FAILURE)
            // A new choice restarts the "backups stopped" clock.
            it[FOLDER_SET] = clock.now().toEpochMilliseconds()
        }
        scheduler.schedule()
    }

    /** Called by the worker after a successful write; [photosLeftOut] is how many photos that run could not include. */
    suspend fun recordSuccess(at: Instant, photosLeftOut: Int) {
        context.autoBackupStore.edit {
            it[LAST_BACKUP] = at.toEpochMilliseconds()
            it[LEFT_OUT] = photosLeftOut
            it.remove(FINISHED_TMP)
        }
    }

    /**
     * The name of a finished backup that was never put in place, if there is one. It outlives a lost
     * or changed folder: the same folder may be chosen again, and in another the name is not there.
     */
    suspend fun finishedTmp(): String? = data.first()[FINISHED_TMP]

    /** Called by the worker once a `.tmp` is complete; [recordSuccess] clears it. */
    suspend fun recordFinishedTmp(name: String) {
        context.autoBackupStore.edit { it[FINISHED_TMP] = name }
    }

    /** Called by the worker when a run gives up after its retries (or can never succeed); shown on the Data screen. */
    suspend fun recordFailure(at: Instant) {
        context.autoBackupStore.edit { it[LAST_FAILURE] = at.toEpochMilliseconds() }
    }

    /** Called by the worker when the folder is unusable: clears it, cancels the job and flags it for the Data screen. */
    suspend fun markLost() {
        folderUri.first()?.let(::release)
        context.autoBackupStore.edit { it.remove(FOLDER); it[LOST] = true; it.remove(LEFT_OUT); it.remove(FOLDER_SET) }
        scheduler.cancel()
    }

    /** True while the persisted write permission for [uri] is still held. */
    fun hasPermission(uri: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }

    private fun release(uri: String) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
            // Already gone.
        }
    }
}
