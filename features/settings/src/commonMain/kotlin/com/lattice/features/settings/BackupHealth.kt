package com.lattice.features.settings

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** How long automatic backup may go without a success before Lattice says it has stopped. */
val STALE_BACKUP_AFTER: Duration = 3.days

/** Everything [AutoBackupSettings] stores, read together; the names are its. */
data class StoredAutoBackup(
    val folderUri: String? = null,
    val folderLost: Boolean = false,
    val folderSetAt: Instant? = null,
    val lastBackup: Instant? = null,
    val lastFailure: Instant? = null,
    val photosLeftOut: Int = 0,
    val encrypted: Boolean = false,
)

/** The stored settings as one value, again on every change. Fails if any of them can't be read. */
fun AutoBackupSettings.stored(): Flow<StoredAutoBackup> = combine(
    combine(folderUri, folderLost, folderSetAt, ::Triple),
    combine(lastBackup, lastFailure, lastPhotosLeftOut, ::Triple),
    lastEncrypted,
) { (folder, lost, setAt), (last, failure, leftOut), encrypted ->
    StoredAutoBackup(folder, lost, setAt, last, failure, leftOut, encrypted)
}

/**
 * True when automatic backup is on ([folder] set) and nothing has succeeded for longer than
 * [STALE_BACKUP_AFTER]: since [lastBackup], or since the folder was chosen ([folderSetAt]) if none
 * has. A folder chosen before Lattice recorded that time, never backed up, is not reported: when
 * it was chosen is unknown.
 */
fun backupStopped(folder: String?, lastBackup: Instant?, folderSetAt: Instant?, now: Instant): Boolean {
    if (folder == null) return false
    val since = lastBackup ?: folderSetAt ?: return false
    return now - since > STALE_BACKUP_AFTER
}

/**
 * How automatic backup is doing. [backupSummary] is the one place that decides it; the Settings
 * home (#168) and the backup page (#171) only word it. Times are the phone's own.
 */
sealed interface BackupSummary {
    /** The folder could not be used any more and was cleared. */
    data object FolderLost : BackupSummary

    /**
     * On, and nothing has succeeded for over [STALE_BACKUP_AFTER] ([backupStopped]). [failure] is the
     * last try that gave up, if it came after [lastBackup]; either is null if there is none.
     */
    data class Stopped(val lastBackup: LocalDateTime?, val failure: LocalDateTime?) : BackupSummary

    /** The last try gave up, at [failure], after the last success; [lastBackup] is null if none has succeeded. */
    data class LastTryFailed(val lastBackup: LocalDateTime?, val failure: LocalDateTime) : BackupSummary

    /** The last backup succeeded but had to leave [count] photos out. */
    data class PhotosLeftOut(val lastBackup: LocalDateTime, val count: Int) : BackupSummary

    data class Ok(val lastBackup: LocalDateTime) : BackupSummary

    /** A folder is set and no backup has run yet. */
    data object FirstSoon : BackupSummary

    /** No folder: automatic backup is off (an old backup date stored from before does not count). */
    data object Off : BackupSummary
}

/**
 * The [BackupSummary] for [stored] at [now]: the first that applies of a lost folder, no folder,
 * [backupStopped], a failure after the last success (or with none), photos left out by the last
 * run, a success, or a folder with nothing yet. Times are in [zone].
 */
fun backupSummary(stored: StoredAutoBackup, now: Instant, zone: TimeZone): BackupSummary {
    val last = stored.lastBackup?.toLocalDateTime(zone)
    val failure = stored.lastFailure
        ?.takeIf { stored.lastBackup == null || it > stored.lastBackup }
        ?.toLocalDateTime(zone)
    return when {
        stored.folderLost -> BackupSummary.FolderLost
        stored.folderUri == null -> BackupSummary.Off
        backupStopped(stored.folderUri, stored.lastBackup, stored.folderSetAt, now) -> BackupSummary.Stopped(last, failure)
        failure != null -> BackupSummary.LastTryFailed(last, failure)
        last == null -> BackupSummary.FirstSoon
        stored.photosLeftOut > 0 -> BackupSummary.PhotosLeftOut(last, stored.photosLeftOut)
        else -> BackupSummary.Ok(last)
    }
}
