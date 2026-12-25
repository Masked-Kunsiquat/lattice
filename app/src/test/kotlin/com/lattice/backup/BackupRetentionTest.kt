package com.lattice.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRetentionTest {
    private fun backup(day: Int) = "lattice-backup-2026-01-%02d.json".format(day)

    @Test fun keepsNewestSeven() {
        // Shuffled on purpose: the order comes from the date in the name, not from list order.
        val names = listOf(5, 1, 9, 3, 7, 2, 8, 4, 6).map(::backup)
        assertEquals(listOf(backup(1), backup(2)), filesToDelete(names).sorted())
    }

    @Test fun ignoresForeignFiles() {
        val names = (1..9).map(::backup) + listOf(
            "notes.txt",
            "lattice-export-2026-01-01.json",
            "lattice-backup-2026-01-01.json.tmp",
            "lattice-backup-2026-1-1.json",
            "my-lattice-backup-2026-01-01.json",
            "lattice-backup-2026-01-01.json (1)",
        )
        val doomed = filesToDelete(names)
        assertEquals(listOf(backup(1), backup(2)), doomed.sorted())
        assertTrue("notes.txt" !in doomed && "lattice-export-2026-01-01.json" !in doomed)
    }

    @Test fun retentionCountsJsonAndZipTogether() {
        // Eight backups, old ones .json and newer ones .zip: the oldest (day 1) is deleted.
        val names = (1..8).map { day -> backup(day).let { if (day <= 4) it else it.removeSuffix(".json") + ".zip" } }
        assertEquals(listOf(backup(1)), filesToDelete(names))
    }

    /** Else encrypted backups would pile up beside the readable ones, or push none of them out (#195). */
    @Test fun retentionCountsEncryptedOnesToo() {
        val names = (1..9).map { day -> backup(day).removeSuffix(".json") + if (day <= 4) ".zip" else "-encrypted.zip" }
        assertEquals(names.take(2), filesToDelete(names).sorted())
        val encrypted = (1..8).map { day -> backup(day).removeSuffix(".json") + "-encrypted.zip" }
        assertEquals(encrypted.take(1), filesToDelete(encrypted))
        assertTrue(isLeftoverTmp(encrypted.first() + ".tmp"))
        assertTrue(isLeftoverTmp(encrypted.first() + ".2.tmp"))
    }

    @Test fun zipTmpFilesAreIgnored() {
        assertTrue(filesToDelete((1..7).map(::backup) + "lattice-backup-2026-01-08.zip.tmp").isEmpty())
    }

    @Test fun fewerThanKeep() {
        assertTrue(filesToDelete(listOf(1, 2, 3).map(::backup)).isEmpty())
    }

    @Test fun onlyForeignFilesDeletesNothing() {
        assertTrue(filesToDelete(listOf("a.json", "lattice-export-2026-01-01.json")).isEmpty())
    }

    @Test fun backupNameForDate() {
        val day = kotlinx.datetime.LocalDate(2026, 12, 4)
        assertEquals("lattice-backup-2026-12-04.zip", backupFileName(day, encrypted = false))
        assertEquals("lattice-backup-2026-12-04-encrypted.zip", backupFileName(day, encrypted = true))
    }

    @Test fun neverDeletesTodaysFile() {
        val today = "lattice-backup-2026-01-01.json"
        val future = (10..17).map { "lattice-backup-2026-02-%02d.json".format(it) } // clock went backwards
        val doomed = filesToDelete(future + today, protect = today)
        assertTrue(today !in doomed)
        // 8 future + today = 9 files; 7 are kept (today plus the 6 newest), 2 deleted.
        assertEquals(2, doomed.size)
    }

    @Test fun failureOutcomeRetriesBeforeGivingUp() {
        assertEquals(FailureOutcome.LOST, failureOutcome(permissionPresent = false, attempt = 0, maxAttempts = 3))
        assertEquals(FailureOutcome.RETRY, failureOutcome(true, 0, 3))
        assertEquals(FailureOutcome.RETRY, failureOutcome(true, 1, 3))
        assertEquals(FailureOutcome.LOST, failureOutcome(true, 2, 3))
    }
}
