package com.lattice.core.data.db

import androidx.room.execSQL
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

class FileDatabaseTest {

    private fun tempFile(): File = File.createTempFile("lattice", ".db").also {
        it.delete()
        it.deleteOnExit()
    }

    private suspend fun LatticeDatabase.trackerCount(): Long = useReaderConnection { c ->
        c.usePrepared("SELECT COUNT(*) FROM trackers") {
            it.step()
            it.getLong(0)
        }
    }

    @Test
    fun foreignKeysOnForWriterAndEveryReader() = runBlocking {
        val db = getDatabaseBuilder(tempFile()).build()
        try {
            val writer = db.useWriterConnection { c ->
                c.usePrepared("PRAGMA foreign_keys") {
                    it.step()
                    it.getLong(0)
                }
            }
            assertEquals(1L, writer)
            // Overlapping readers force the pool to open more than one reader connection.
            val readers = (1..8).map {
                async(Dispatchers.Default) {
                    db.useReaderConnection { c ->
                        val v = c.usePrepared("PRAGMA foreign_keys") { s ->
                            s.step()
                            s.getLong(0)
                        }
                        delay(100)
                        v
                    }
                }
            }.awaitAll()
            assertTrue(readers.all { it == 1L }, "reader pragma values: $readers")
        } finally {
            db.close()
        }
    }

    @Test
    fun entryContactForMissingEntryFailsOnWriter() = runBlocking {
        val db = getDatabaseBuilder(tempFile()).build()
        try {
            val e = assertFailsWith<Exception> {
                db.useWriterConnection { c ->
                    c.execSQL("INSERT INTO people (display_name, created_at, archived) VALUES ('A', 0, 0)")
                    c.execSQL("INSERT INTO entry_contacts (entry_id, person_id, mode) VALUES (999, 1, NULL)")
                }
            }
            assertTrue(e.message.orEmpty().contains("FOREIGN KEY"), e.message)
        } finally {
            db.close()
        }
    }

    @Test
    fun reopenDoesNotReseed() = runBlocking {
        val file = tempFile()
        getDatabaseBuilder(file).build().let { db ->
            assertEquals(12L, db.trackerCount())
            db.close()
        }
        getDatabaseBuilder(file).build().let { db ->
            assertEquals(12L, db.trackerCount())
            db.close()
        }
    }
}
