package com.lattice.features.settings

import kotlinx.datetime.LocalDate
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
    private fun summary(
        folder: String? = this.folder,
        lost: Boolean = false,
        last: Instant? = null,
        setAt: Instant? = now - 30.days,
        failure: Instant? = null,
        leftOut: Int = 0,
    ) = backupSummary(folder, lost, last, setAt, failure, leftOut, now, zone)

    @Test fun lostBeatsEverything() =
        assertEquals(BackupSummary.FolderLost, summary(folder = null, lost = true, last = now - 10.days, failure = now - 1.days, leftOut = 2))

    @Test fun noFolderIsOffEvenWithAnOldBackup() =
        assertEquals(BackupSummary.Off, summary(folder = null, last = now - 1.days, failure = now - 1.minutes))

    @Test fun staleIsStopped() =
        assertEquals(BackupSummary.Stopped, summary(last = now - 4.days, failure = now - 1.days, leftOut = 3))

    @Test fun aFailureAfterTheLastBackup() =
        assertEquals(BackupSummary.LastTryFailed(LocalDate(2026, 12, 11)), summary(last = now - 2.days, failure = now - 1.days, leftOut = 3))

    @Test fun aFailureBeforeTheLastBackupIsOver() =
        assertEquals(BackupSummary.Ok(LocalDate(2026, 12, 12)), summary(last = now - 1.days, failure = now - 2.days))

    @Test fun aFailureWithNoBackupEver() =
        assertEquals(BackupSummary.LastTryFailed(null), summary(setAt = now - 1.days, failure = now - 1.minutes))

    @Test fun photosLeftOut() =
        assertEquals(BackupSummary.PhotosLeftOut(LocalDate(2026, 12, 12), 3), summary(last = now - 1.days, leftOut = 3))

    @Test fun aRecentSuccessIsOk() =
        assertEquals(BackupSummary.Ok(LocalDate(2026, 12, 12)), summary(last = now - 1.days))

    /** The date is the backup's day where the phone is: 02:00 UTC on Dec 13 is still Dec 12 in New York. */
    @Test fun theDateIsTheLocalDay() =
        assertEquals(BackupSummary.Ok(LocalDate(2026, 12, 12)), summary(last = Instant.parse("2026-12-13T02:00:00Z")))

    @Test fun aFolderWithNothingYetIsFirstSoon() =
        assertEquals(BackupSummary.FirstSoon, summary(setAt = now - 1.days))
}
