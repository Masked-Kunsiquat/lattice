package com.lattice.core.data.db

import android.content.Context
import androidx.room.execSQL
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.test.core.app.ApplicationProvider
import com.lattice.core.data.db.entities.EntryEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EncryptedDatabaseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clean() {
        LatticeDatabase.closeAndReset()
        context.deleteDatabase(LATTICE_DATABASE_NAME)
    }

    @After
    fun tearDown() {
        LatticeDatabase.closeAndReset()
        context.deleteDatabase(LATTICE_DATABASE_NAME)
    }

    private fun sampleEntry() = EntryEntity(
        kind = EntryKind.ENTRY, occurredAt = 1L, localDate = "2026-01-01",
        text = "hello", createdAt = 1L, updatedAt = 1L,
    )

    @Test
    fun fileIsEncryptedAndReadsBack() = runBlocking {
        val id = LatticeDatabase.getDatabase(context).journalDao().insertEntry(sampleEntry())
        LatticeDatabase.closeAndReset()

        val header = File(context.getDatabasePath(LATTICE_DATABASE_NAME).path).inputStream().use {
            ByteArray(16).also { b -> it.read(b) }
        }
        assertTrue(!header.contentEquals("SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)), "database file is plaintext")

        val read = LatticeDatabase.getDatabase(context).journalDao().getEntry(id)
        assertNotNull(read)
        assertEquals("hello", read.text)
    }

    @Test
    fun foreignKeysAreOnAndEnforced() = runBlocking {
        val db = LatticeDatabase.getDatabase(context)
        val fk = db.useWriterConnection { c -> c.usePrepared("PRAGMA foreign_keys") { it.step(); it.getLong(0) } }
        assertEquals(1L, fk, "foreign_keys pragma on writer")
        val readerFk = db.useReaderConnection { c -> c.usePrepared("PRAGMA foreign_keys") { it.step(); it.getLong(0) } }
        assertEquals(1L, readerFk, "foreign_keys pragma on reader")
        val e = assertFailsWith<Exception> {
            db.useWriterConnection { c ->
                c.execSQL("INSERT INTO people (display_name, created_at, archived) VALUES ('A', 0, 0)")
                c.execSQL("INSERT INTO entry_contacts (entry_id, person_id, mode) VALUES (999, 1, NULL)")
            }
        }
        assertTrue(e.message.orEmpty().contains("FOREIGN KEY", ignoreCase = true), e.message)
    }
}
