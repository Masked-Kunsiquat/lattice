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
import java.security.KeyStore
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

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

    /** Writes a version 1 database encrypted with the app's real key, as the previous build left it. */
    private fun createEncryptedV1() {
        System.loadLibrary("sqlcipher")
        val file = context.getDatabasePath(LATTICE_DATABASE_NAME).also { it.parentFile?.mkdirs() }
        val v1 = net.zetetic.database.sqlcipher.SQLiteDatabase.openOrCreateDatabase(
            file.path, DatabaseKeyStore(context).passphrase(), null, null, null,
        )
        v1.use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, " +
                    "`occurred_at` INTEGER NOT NULL, `local_date` TEXT NOT NULL, `valence` REAL, `energy` REAL, " +
                    "`text` TEXT NOT NULL DEFAULT '', `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)",
            )
            db.execSQL(
                "INSERT INTO entries (id, kind, occurred_at, local_date, text, created_at, updated_at) " +
                    "VALUES (7, 'entry', 1, '2026-01-01', 'from v1', 1, 1)",
            )
            db.version = 1
        }
    }

    @Test
    fun migratesEncryptedV1ToV2() = runBlocking {
        createEncryptedV1()

        val db = LatticeDatabase.getDatabase(context)
        val entry = db.journalDao().getEntry(7)
        assertNotNull(entry)
        assertEquals("from v1", entry.text)

        val categories = db.useReaderConnection { c ->
            c.usePrepared("SELECT builtin_key FROM detail_categories ORDER BY sort_order") { s ->
                buildList { while (s.step()) add(s.getText(0)) }
            }
        }
        assertEquals(listOf("notes", "likes", "dislikes"), categories)
        val labels = db.useReaderConnection { c ->
            c.usePrepared("SELECT builtin_key FROM relationship_labels ORDER BY sort_order") { s ->
                buildList { while (s.step()) add(s.getText(0)) }
            }
        }
        assertEquals(listOf("family", "friend", "work"), labels)
    }
}
