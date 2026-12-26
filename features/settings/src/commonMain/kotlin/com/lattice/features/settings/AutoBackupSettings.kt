package com.lattice.features.settings

import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * The automatic backup's settings: the folder the daily backup is written to and when it last
 * succeeded. The Android implementation (`BackupFolderStore` in the app module) persists them in
 * a small DataStore, takes the persistable URI permission and schedules or cancels the daily job.
 */
interface AutoBackupSettings {
    /** The chosen folder (a tree URI), or null when automatic backup is off. */
    val folderUri: Flow<String?>

    /** When the last backup was written successfully, or null if none has been. */
    val lastBackup: Flow<Instant?>

    /**
     * True when the folder was cleared because it could not be used any more (permission revoked,
     * folder deleted). Reset by the next [setFolder].
     */
    val folderLost: Flow<Boolean>

    /** How many photos the last automatic backup had to leave out (unreadable files); 0 when none. */
    val lastPhotosLeftOut: Flow<Int>

    /** Whether the last automatic backup was encrypted (#195). */
    val lastEncrypted: Flow<Boolean>

    /** When the current folder was chosen; null when off, or chosen before Lattice recorded it. */
    val folderSetAt: Flow<Instant?>

    /** When an automatic backup last gave up after its retries; null if none has. */
    val lastFailure: Flow<Instant?>

    /** Turns automatic backup on for [uri], or off for null. Throws if the folder cannot be used. */
    suspend fun setFolder(uri: String?)

    /**
     * How many of Lattice's own backups in [folder] anyone can read, once the last one is encrypted;
     * 0 before that, or when it is no longer the chosen folder. Throws if it can't be read.
     */
    suspend fun readableBackups(folder: String): Int

    /** Deletes those, and nothing else. Touches nothing when [folder] is no longer the chosen one. */
    suspend fun deleteReadableBackups(folder: String): ReadableDeleted

    /** Has a backup made now, in the background, beside the daily ones. Does nothing without a folder. */
    suspend fun backUpNow()
}

/** What came of deleting the readable backups: how many went, and how many are still there. */
data class ReadableDeleted(val deleted: Int, val left: Int)
