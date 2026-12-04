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

    @Test fun fewerThanKeep() {
        assertTrue(filesToDelete(listOf(1, 2, 3).map(::backup)).isEmpty())
    }

    @Test fun onlyForeignFilesDeletesNothing() {
        assertTrue(filesToDelete(listOf("a.json", "lattice-export-2026-01-01.json")).isEmpty())
    }

    @Test fun backupNameForDate() {
        assertEquals("lattice-backup-2026-12-04.json", backupFileName(kotlinx.datetime.LocalDate(2026, 12, 4)))
    }
}
