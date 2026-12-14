package com.lattice.features.settings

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
}
