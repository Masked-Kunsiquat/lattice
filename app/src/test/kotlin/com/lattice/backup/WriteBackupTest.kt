package com.lattice.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Whole runs of the daily backup into a folder in memory, one after another. */
class WriteBackupTest {
    private val today = "lattice-backup-2026-12-24.zip"
    private val folder = Folder()

    /** What the app remembers between runs; a success clears it, as `BackupFolderStore.recordSuccess` does. */
    private var finished: String? = null

    private class Folder : BackupFolder<Int> {
        val files = linkedMapOf<Int, Pair<String, ByteArray>>()
        var canPutInPlace = true
        private var next = 0

        val contents: Map<String, String> get() = files.values.associate { (name, bytes) -> name to bytes.decodeToString() }

        fun put(name: String, text: String) {
            files[next++] = name to text.toByteArray()
        }

        override fun list() = files.map { (id, file) -> BackupFolder.Item(id, file.first) }
        override fun create(name: String, mime: String): Int {
            check(files.values.none { it.first == name }) { "$name exists" }
            if (!canPutInPlace && !name.endsWith(".tmp")) throw IOException("no")
            return next++.also { files[it] = name to ByteArray(0) }
        }
        override fun read(file: Int): InputStream = ByteArrayInputStream(files.getValue(file).second)
        override fun write(file: Int): OutputStream = object : ByteArrayOutputStream() {
            override fun close() {
                files[file] = files.getValue(file).first to toByteArray()
            }
        }
        override fun rename(file: Int, name: String): Boolean {
            if (!canPutInPlace) throw FileNotFoundException("no")
            files[file] = name to files.getValue(file).second
            return true
        }
        override fun delete(file: Int) {
            files.remove(file)
        }
    }

    private fun run(text: String, name: String = today, fail: Boolean = false) = runBlocking {
        folder.writeBackup(name, finished, onFinished = { finished = it }) { sink ->
            val bytes = text.toByteArray()
            sink.write(bytes, 0, bytes.size)
            if (fail) throw IOException("full")
            0
        }
        finished = null
    }

    private fun failingRun(text: String, name: String = today, fail: Boolean = false) {
        assertThrows(IOException::class.java) { run(text, name, fail) }
    }

    @Test fun aRunReplacesTheSameDay() {
        folder.put(today, "morning")
        run("evening")
        assertEquals(mapOf(today to "evening"), folder.contents)
    }

    /** The finished backup is the only one of the day: a later run that fails must not take it along. */
    @Test fun aFinishedBackupOutlivesARunThatFailsAfterIt() {
        folder.canPutInPlace = false
        failingRun("first")
        assertEquals(mapOf("$today.tmp" to "first"), folder.contents)
        failingRun("second", fail = true)
        assertEquals(mapOf("$today.tmp" to "first"), folder.contents)
        folder.canPutInPlace = true
        run("third")
        assertEquals(mapOf(today to "third"), folder.contents)
    }

    /** However often it goes wrong, the newest finished one and the one before it are the most that stay. */
    @Test fun finishedBackupsDoNotPileUp() {
        folder.canPutInPlace = false
        for (day in 20..24) {
            failingRun("day $day", "lattice-backup-2026-12-$day.zip")
            failingRun("day $day again", "lattice-backup-2026-12-$day.zip")
        }
        assertEquals(2, folder.contents.size)
        assertEquals("day 24 again", folder.contents[finished])
        folder.canPutInPlace = true
        run("good", "lattice-backup-2026-12-25.zip")
        assertEquals(mapOf("lattice-backup-2026-12-25.zip" to "good"), folder.contents)
    }

    /** A run killed half-way leaves a .tmp nobody recorded. */
    @Test fun aHalfWrittenLeftoverGoesFirst() {
        folder.put("$today.tmp", "hal")
        folder.put("notes.tmp", "mine")
        run("whole")
        assertEquals(mapOf("notes.tmp" to "mine", today to "whole"), folder.contents)
    }

    /** If the name can't be recorded the old backup must still be there. */
    @Test fun theOldBackupStaysWhenTheNewOneCannotBeRecorded() {
        folder.put(today, "old")
        assertThrows(IOException::class.java) {
            runBlocking { folder.writeBackup(today, null, onFinished = { throw IOException("settings") }) { 0 } }
        }
        assertEquals(mapOf(today to "old"), folder.contents)
    }
}
