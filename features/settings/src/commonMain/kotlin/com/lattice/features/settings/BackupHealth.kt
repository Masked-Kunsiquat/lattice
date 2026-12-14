package com.lattice.features.settings

import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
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

/**
 * [backupStopped] for the stored settings, read through [clock] each time they change and each
 * time [recheck] emits (the screen resuming: time passes without a settings change); false if
 * they can't be read. Each recheck reads them afresh, so a failed read is tried again on the next.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun backupStoppedFlow(settings: AutoBackupSettings, clock: AppClock, recheck: Flow<Any>): Flow<Boolean> =
    recheck.flatMapLatest {
        combine(settings.folderUri, settings.lastBackup, settings.folderSetAt) { folder, last, setAt ->
            backupStopped(folder, last, setAt, clock.now())
        }.catch { e ->
            if (e is CancellationException) throw e
            emit(false)
        }
    }.distinctUntilChanged()
