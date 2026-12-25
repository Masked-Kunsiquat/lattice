package com.lattice.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The no-rename fallback: the completed .tmp is copied into the final file, never exported twice. */
class CopyCompletedBackupTest {
    private val tmpBytes = ByteArray(200_000) { (it % 251).toByte() }

    private class Target {
        var created = false
        var deleted = false
        val out = ByteArrayOutputStream()
    }

    @Test fun copiesTheTmpBytesAndThenDeletesTheTmp() {
        val target = Target()
        var tmpDeleted = false
        copyCompletedBackup(
            openSource = { ByteArrayInputStream(tmpBytes) },
            createTarget = {
                target.created = true
                target
            },
            openTarget = { it.out },
            deleteTarget = { it.deleted = true },
            deleteSource = { tmpDeleted = true },
        )
        assertArrayEquals(tmpBytes, target.out.toByteArray())
        assertTrue(tmpDeleted)
        assertFalse(target.deleted)
    }

    @Test fun aFailedCopyRemovesThePartialFileAndKeepsTheTmp() {
        val target = Target()
        var tmpDeleted = false
        var written = 0
        val failing = object : OutputStream() {
            override fun write(b: Int) {
                if (++written > 1000) throw IOException("disk full")
            }
        }
        val error = runCatching {
            copyCompletedBackup(
                openSource = { ByteArrayInputStream(tmpBytes) },
                createTarget = {
                    target.created = true
                    target
                },
                openTarget = { failing },
                deleteTarget = { it.deleted = true },
                deleteSource = { tmpDeleted = true },
            )
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(target.deleted)
        assertFalse("the completed .tmp is the only full backup: it is kept", tmpDeleted)
    }

    @Test fun anUnreadableTmpCreatesNothingAndKeepsTheTmp() {
        var created = 0
        var tmpDeleted = false
        val error = runCatching {
            copyCompletedBackup<Target>(
                openSource = { throw IOException("gone") },
                createTarget = {
                    created++
                    Target()
                },
                openTarget = { it.out },
                deleteTarget = { it.deleted = true },
                deleteSource = { tmpDeleted = true },
            )
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(0, created)
        assertFalse(tmpDeleted)
    }
}
