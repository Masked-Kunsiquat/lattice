package com.lattice.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.execSQL
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.test.core.app.ApplicationProvider
import com.lattice.core.data.db.entities.EntryEntity
import java.io.File
import java.security.KeyStore
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Before
import org.junit.Test

class EncryptedDatabaseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val keyFile get() = File(context.noBackupFilesDir, "db.key")

    private fun resetAll() {
        LatticeDatabase.closeAndReset()
        context.deleteDatabase(LATTICE_DATABASE_NAME)
        keyFile.delete()
        File(context.noBackupFilesDir, "db.key.tmp").delete()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("lattice_db_wrap")
    }

    @Before
    fun clean() = resetAll()

    @After
    fun tearDown() = resetAll()

    private fun createDbThenClose(): File {
        runBlocking { LatticeDatabase.getDatabase(context).journalDao().insertEntry(sampleEntry()) }
        LatticeDatabase.closeAndReset()
        return context.getDatabasePath(LATTICE_DATABASE_NAME)
    }

    @Test
    fun keyFileWithoutKeystoreKeyThrowsKeyLost() {
        val db = createDbThenClose()
        val size = db.length()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("lattice_db_wrap")
        assertFailsWith<DatabaseKeyLostException> { LatticeDatabase.getDatabase(context) }
        assertTrue(db.exists())
        assertEquals(size, db.length())
        // The decrypt path must not have minted a replacement Keystore key.
        assertTrue(!KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias("lattice_db_wrap"))
    }

    @Test
    fun missingKeyFileWithExistingDbThrowsKeyLost() {
        val db = createDbThenClose()
        val size = db.length()
        assertTrue(keyFile.delete())
        assertFailsWith<DatabaseKeyLostException> { LatticeDatabase.getDatabase(context) }
        assertTrue(db.exists())
        assertEquals(size, db.length())
        assertTrue(!keyFile.exists(), "must not mint a new key file")
    }

    @Test
    fun truncatedKeyFileThrowsKeyLost() {
        val db = createDbThenClose()
        val size = db.length()
        keyFile.writeBytes(keyFile.readBytes().copyOf(5))
        assertFailsWith<DatabaseKeyLostException> { LatticeDatabase.getDatabase(context) }
        assertEquals(size, db.length())
    }

    private fun sampleEntry() = EntryEntity(
        kind = EntryKind.ENTRY,
        occurredAt = 1L,
        localDate = "2026-01-01",
        text = "hello",
        createdAt = 1L,
        updatedAt = 1L,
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
    fun newDatabaseUsesTheRawKey() = runBlocking {
        LatticeDatabase.getDatabase(context).journalDao().insertEntry(sampleEntry())
        LatticeDatabase.closeAndReset()
        val raw = rawKeyLiteral(DatabaseKeyStore(context).passphrase())
        val path = context.getDatabasePath(LATTICE_DATABASE_NAME).path
        val texts = SQLiteDatabase.openDatabase(path, raw, null, SQLiteDatabase.OPEN_READWRITE, null, null).use { db ->
            db.query("SELECT text FROM entries").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        }
        assertEquals(listOf("hello"), texts)
    }

    @Test
    fun legacyDatabaseOpensAfterUpdate() = runBlocking {
        // A journal written by an earlier version: the same key, as a passphrase.
        val path = context.getDatabasePath(LATTICE_DATABASE_NAME).absolutePath
        System.loadLibrary("sqlcipher")
        val legacy = Room.databaseBuilder<LatticeDatabase>(context, path)
            .openHelperFactory(SupportOpenHelperFactory(DatabaseKeyStore(context).passphrase()))
            .configureLatticeDatabase()
            .build()
        val id = legacy.journalDao().insertEntry(sampleEntry())
        legacy.close()

        val read = LatticeDatabase.getDatabase(context).journalDao().getEntry(id)
        assertEquals("hello", read?.text)
        assertTrue(!File("$path$PRE_RAW_KEY_SUFFIX").exists())
    }

    @Test
    fun ftsFindsAnEntryUnderSqlCipher() = runBlocking {
        val db = LatticeDatabase.getDatabase(context)
        val id = db.journalDao().insertEntry(sampleEntry().copy(text = "Café au lait"))
        val found = db.useReaderConnection { c ->
            c.usePrepared("SELECT rowid FROM entries_fts WHERE entries_fts MATCH 'cafe'") { s ->
                buildList { while (s.step()) add(s.getLong(0)) }
            }
        }
        assertEquals(listOf(id), found)
    }

    @Test
    fun anEncryptedVersionOneJournalMigrates() = runBlocking {
        // A journal from before search: version 1, under the raw key, with entries.
        System.loadLibrary("sqlcipher")
        val file = context.getDatabasePath(LATTICE_DATABASE_NAME).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, rawKeyLiteral(DatabaseKeyStore(context).passphrase()), null, null, null).use { db ->
            SCHEMA_V1.forEach { db.execSQL(it) }
            db.execSQL(
                "INSERT INTO entries (kind, occurred_at, local_date, text, created_at, updated_at) " +
                    "VALUES ('entry', 1, '2026-01-01', 'Bowl of phở by the river', 1, 1)",
            )
            db.execSQL("PRAGMA user_version = 1")
        }

        // Room migrates and validates it on open.
        val db = LatticeDatabase.getDatabase(context)
        suspend fun matches(q: String): List<Long> = db.useReaderConnection { c ->
            c.usePrepared("SELECT rowid FROM entries_fts WHERE entries_fts MATCH ?") { s ->
                s.bindText(1, q)
                buildList { while (s.step()) add(s.getLong(0)) }
            }
        }
        assertEquals(listOf(1L), matches("\"pho*\""))
        // The sync triggers are there: an edit moves the index.
        db.useWriterConnection { it.execSQL("UPDATE entries SET text = 'Kayak trip' WHERE id = 1") }
        assertEquals(emptyList(), matches("\"river*\""))
        assertEquals(listOf(1L), matches("\"kayak*\""))
        // Version 1 reaches the current version, with the people's photos table and its index.
        val version = db.useReaderConnection { c ->
            c.usePrepared("PRAGMA user_version") {
                it.step()
                it.getLong(0)
            }
        }
        assertEquals(3L, version)
        assertEquals(0, db.photoDao().personPhotoCount())
        val photoIndexes = db.useReaderConnection { c ->
            c.usePrepared("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'person_photos'") { s ->
                buildList { while (s.step()) add(s.getText(0)) }
            }
        }
        assertTrue("index_person_photos_file_name" in photoIndexes, photoIndexes.toString())
    }

    @Test
    fun foreignKeysAreOnAndEnforced() = runBlocking {
        val db = LatticeDatabase.getDatabase(context)
        val fk = db.useWriterConnection { c ->
            c.usePrepared("PRAGMA foreign_keys") {
                it.step()
                it.getLong(0)
            }
        }
        assertEquals(1L, fk, "foreign_keys pragma on writer")
        val readerFk = db.useReaderConnection { c ->
            c.usePrepared("PRAGMA foreign_keys") {
                it.step()
                it.getLong(0)
            }
        }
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
