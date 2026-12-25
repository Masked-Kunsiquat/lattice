package com.lattice.features.settings

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class BackupHealthTest {
    private val now = Instant.parse("2026-12-13T12:00:00Z")
    private val folder = "content://tree/backups"

    @Test fun noFolderIsNeverStopped() =
        assertFalse(backupStopped(null, now - 30.days, now - 30.days, now))

    @Test fun recentBackupIsFine() =
        assertFalse(backupStopped(folder, now - 2.days, now - 30.days, now))

    @Test fun backupOlderThanThreeDaysIsStopped() =
        assertTrue(backupStopped(folder, now - 3.days - 1.minutes, now - 30.days, now))

    @Test fun noBackupFourDaysAfterChoosingTheFolderIsStopped() =
        assertTrue(backupStopped(folder, null, now - 4.days, now))

    @Test fun noBackupOneDayAfterChoosingTheFolderIsFine() =
        assertFalse(backupStopped(folder, null, now - 1.days, now))

    @Test fun unknownStartIsNotReported() =
        assertFalse(backupStopped(folder, null, null, now))

    private val zone = TimeZone.of("America/New_York")

    /** [now]'s time of day where the phone is, on December [day]. */
    private fun at(day: Int) = LocalDateTime(2026, 12, day, 7, 0)

    private fun summary(
        folder: String? = this.folder,
        lost: Boolean = false,
        last: Instant? = null,
        setAt: Instant? = now - 30.days,
        failure: Instant? = null,
        leftOut: Int = 0,
    ) = backupSummary(StoredAutoBackup(folder, lost, setAt, last, failure, leftOut), now, zone)

    @Test fun lostBeatsEverything() =
        assertEquals(BackupSummary.FolderLost, summary(folder = null, lost = true, last = now - 10.days, failure = now - 1.days, leftOut = 2))

    @Test fun noFolderIsOffEvenWithAnOldBackup() =
        assertEquals(BackupSummary.Off, summary(folder = null, last = now - 1.days, failure = now - 1.minutes))

    @Test fun staleIsStopped() =
        assertEquals(BackupSummary.Stopped(at(9), at(12)), summary(last = now - 4.days, failure = now - 1.days, leftOut = 3))

    @Test fun aFailureAfterTheLastBackup() =
        assertEquals(BackupSummary.LastTryFailed(at(11), at(12)), summary(last = now - 2.days, failure = now - 1.days, leftOut = 3))

    @Test fun aFailureBeforeTheLastBackupIsOver() =
        assertEquals(BackupSummary.Ok(at(12)), summary(last = now - 1.days, failure = now - 2.days))

    @Test fun aFailureWithNoBackupEver() =
        assertEquals(BackupSummary.LastTryFailed(null, at(12)), summary(setAt = now - 2.days, failure = now - 1.days))

    /** A failure from before the last backup is over, so a stopped backup doesn't mention it. */
    @Test fun stoppedLeavesOutAnOlderFailure() =
        assertEquals(BackupSummary.Stopped(at(9), null), summary(last = now - 4.days, failure = now - 5.days))

    @Test fun photosLeftOut() =
        assertEquals(BackupSummary.PhotosLeftOut(at(12), 3), summary(last = now - 1.days, leftOut = 3))

    @Test fun aRecentSuccessIsOk() =
        assertEquals(BackupSummary.Ok(at(12)), summary(last = now - 1.days))

    /** The date is the backup's day where the phone is: 02:00 UTC on Dec 13 is still Dec 12 in New York. */
    @Test fun theDateIsTheLocalDay() =
        assertEquals(BackupSummary.Ok(LocalDateTime(2026, 12, 12, 21, 0)), summary(last = Instant.parse("2026-12-13T02:00:00Z")))

    @Test fun aFolderWithNothingYetIsFirstSoon() =
        assertEquals(BackupSummary.FirstSoon, summary(setAt = now - 1.days))
}
