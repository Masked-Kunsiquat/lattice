package com.lattice.backup

import java.io.IOException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
        write("first.zip", "one")
        assertEquals("two", write("second.zip", "two").readText())
        assertEquals(listOf("second.zip"), folder.list()!!.toList())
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
        assertTrue(!shared.exists())
    }
}
