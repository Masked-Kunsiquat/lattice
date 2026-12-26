package com.lattice.backup

import java.io.IOException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SharedFilesTest {
    @get:Rule val root = TemporaryFolder()
    private val folder by lazy { root.root.resolve("shared-backup") }
    private val files by lazy { SharedFiles(folder) }

    private fun write(name: String, text: String) = runBlocking { files.write(name) { it.write(text.toByteArray(), 0, text.length) } }

    @Test fun eachShareReplacesTheLast() {
        val first = write("a.zip", "one")
        val second = write("a.zip", "two")
        assertEquals("two", second.readText())
        assertEquals("a.zip", second.name)
        // Whoever was given the first must not find the second there (CodeRabbit on #219).
        assertFalse(first.exists())
        assertEquals(1, folder.list()!!.size)
    }

    @Test fun aFailureLeavesNoFile() {
        assertThrows(IOException::class.java) {
            runBlocking {
                files.write("a.zip") {
                    it.write(ByteArray(10), 0, 10)
                    throw IOException("disk full")
                }
            }
        }
        assertTrue(folder.list()!!.isEmpty())
    }

    /** The app it was sent to may still be uploading it. */
    @Test fun itStaysForADay() {
        files.sweep(Instant.fromEpochMilliseconds(0)) // nothing shared yet
        val shared = write("a.zip", "one")
        val at = Instant.fromEpochMilliseconds(shared.lastModified())
        files.sweep(at + 23.hours)
        assertTrue(shared.exists())
        files.sweep(at + 25.hours)
        assertFalse(shared.exists())
        assertTrue(folder.list()!!.isEmpty())
    }
}
