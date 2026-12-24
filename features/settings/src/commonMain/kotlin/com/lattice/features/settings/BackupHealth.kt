package com.lattice.features.settings

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** How long automatic backup may go without a success before Lattice says it has stopped. */
val STALE_BACKUP_AFTER: Duration = 3.days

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

/** What the Settings home says about automatic backup (#168), the first state that applies. */
sealed interface BackupSummary {
    /** The folder could not be used any more and was cleared. */
    data object FolderLost : BackupSummary

    /** On, and nothing has succeeded for over [STALE_BACKUP_AFTER] ([backupStopped]). */
    data object Stopped : BackupSummary

    /** The last try gave up after the last success; [lastBackup] is null if none has succeeded. */
    data class LastTryFailed(val lastBackup: LocalDate?) : BackupSummary

    /** The last backup succeeded but had to leave [count] photos out. */
    data class PhotosLeftOut(val lastBackup: LocalDate, val count: Int) : BackupSummary

    data class Ok(val lastBackup: LocalDate) : BackupSummary

    /** A folder is set and no backup has run yet. */
    data object FirstSoon : BackupSummary

    /** No folder: automatic backup is off (an old backup date stored from before does not count). */
    data object Off : BackupSummary
}

/**
 * The [BackupSummary] for the stored settings at [now]: the first that applies of a [lost] folder,
 * no [folder], [backupStopped], a [failure] after the [last] success (or with none), [photosLeftOut]
 * by the last run, a success, or a folder with nothing yet. Dates are [last]'s day in [zone].
 */
fun backupSummary(
    folder: String?,
    lost: Boolean,
    last: Instant?,
    setAt: Instant?,
    failure: Instant?,
    photosLeftOut: Int,
    now: Instant,
    zone: TimeZone,
): BackupSummary {
    val lastDay = last?.toLocalDateTime(zone)?.date
    return when {
        lost -> BackupSummary.FolderLost
        folder == null -> BackupSummary.Off
        backupStopped(folder, last, setAt, now) -> BackupSummary.Stopped
        failure != null && (last == null || failure > last) -> BackupSummary.LastTryFailed(lastDay)
        photosLeftOut > 0 && lastDay != null -> BackupSummary.PhotosLeftOut(lastDay, photosLeftOut)
        lastDay != null -> BackupSummary.Ok(lastDay)
        else -> BackupSummary.FirstSoon
    }
}
