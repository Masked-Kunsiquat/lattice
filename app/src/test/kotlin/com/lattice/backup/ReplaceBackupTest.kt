package com.lattice.backup

import com.lattice.data.openTruncating
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A finished backup is never thrown away, whatever the storage app does. */
class ReplaceBackupTest {
    private val steps = mutableListOf<String>()

    private fun replace(
        write: () -> Int = { 3 },
        rename: () -> Boolean = { true },
        copy: () -> Unit = {},
    ): Int = runBlocking {
        replaceBackup(
            writeTmp = {
                steps += "write"
                write()
            },
            deleteTmp = { steps += "delete tmp" },
            deleteOld = { steps += "delete old" },
            rename = {
                steps += "rename"
                rename()
            },
            copy = {
                steps += "copy"
                copy()
            },
        )
    }

    @Test fun theOldBackupGoesOnceTheNewOneIsComplete() {
        assertEquals(3, replace())
        assertEquals(listOf("write", "delete old", "rename"), steps)
    }

    @Test fun aFailedWriteDropsTheTmpAndKeepsTheOldBackup() {
        assertThrows(IOException::class.java) { replace(write = { throw IOException("full") }) }
        assertEquals(listOf("write", "delete tmp"), steps)
    }

    /** The old backup is gone by now, so the finished .tmp is the only copy of today's. */
    @Test fun aRenameThatFailsAnyWayIsCopiedInstead() {
        val failures = listOf<() -> Boolean>(
            { false },
            { throw FileNotFoundException("gone") },
            { throw UnsupportedOperationException() },
            { throw IllegalStateException() },
            { throw SecurityException() },
        )
        for (failure in failures) {
            steps.clear()
            assertEquals(3, replace(rename = failure))
            assertEquals(listOf("write", "delete old", "rename", "copy"), steps)
        }
    }

    @Test fun whenTheCopyFailsTooTheTmpIsKept() {
        assertThrows(IOException::class.java) {
            replace(rename = { throw FileNotFoundException("gone") }, copy = { throw IOException("full") })
        }
        assertFalse("delete tmp" in steps)
    }

    @Test fun aTmpLeftBehindIsToldApartFromOtherFiles() {
        assertTrue(isLeftoverTmp("lattice-backup-2026-12-24.zip.tmp"))
        assertTrue(isLeftoverTmp("lattice-backup-2026-12-24.zip.2.tmp"))
        assertFalse(isLeftoverTmp("lattice-backup-2026-12-24.zip"))
        assertFalse(isLeftoverTmp("lattice-export-2026-12-24.zip.tmp"))
        assertFalse(isLeftoverTmp("notes.tmp"))
    }

    @Test fun aStorageAppThatRejectsTruncatingIsAskedAgainWithoutIt() {
        val out = ByteArrayOutputStream()
        for (refusal in listOf(FileNotFoundException("wt"), IllegalArgumentException("wt"))) {
            val modes = mutableListOf<String>()
            assertSame(
                out,
                openTruncating { mode ->
                    modes += mode
                    if (mode == "wt") throw refusal else out
                },
            )
            assertEquals(listOf("wt", "w"), modes)
        }
        assertSame(out, openTruncating { out })
        assertThrows(FileNotFoundException::class.java) { openTruncating { throw FileNotFoundException("no folder") } }
        assertThrows(IOException::class.java) { openTruncating { null } }
    }
}
