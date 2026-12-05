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

    /** Every statement of the version 1 schema, copied verbatim from `schemas/.../1.json` (tables, indices, setupQueries). */
    private val v1Schema = listOf(
        "CREATE TABLE IF NOT EXISTS `entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, `occurred_at` INTEGER NOT NULL, `local_date` TEXT NOT NULL, `valence` REAL, `energy` REAL, `text` TEXT NOT NULL DEFAULT '', `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_entries_local_date` ON `entries` (`local_date`)",
        "CREATE TABLE IF NOT EXISTS `trackers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tag` TEXT NOT NULL, `label` TEXT NOT NULL, `emoji` TEXT NOT NULL, `kind` TEXT NOT NULL, `unit` TEXT, `on_board` INTEGER NOT NULL, `board_order` INTEGER NOT NULL, `archived` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_trackers_tag` ON `trackers` (`tag`)",
        "CREATE TABLE IF NOT EXISTS `tracker_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `entry_id` INTEGER NOT NULL, `tracker_id` INTEGER NOT NULL, `value` REAL, `source` TEXT NOT NULL, FOREIGN KEY(`entry_id`) REFERENCES `entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`tracker_id`) REFERENCES `trackers`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        "CREATE INDEX IF NOT EXISTS `index_tracker_events_entry_id` ON `tracker_events` (`entry_id`)",
        "CREATE INDEX IF NOT EXISTS `index_tracker_events_tracker_id` ON `tracker_events` (`tracker_id`)",
        "CREATE TABLE IF NOT EXISTS `people` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `display_name` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `archived` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `person_handles` (`handle` TEXT NOT NULL, `person_id` INTEGER NOT NULL, `is_primary` INTEGER NOT NULL, PRIMARY KEY(`handle`), FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_person_handles_person_id` ON `person_handles` (`person_id`)",
        "CREATE TABLE IF NOT EXISTS `entry_contacts` (`entry_id` INTEGER NOT NULL, `person_id` INTEGER NOT NULL, `mode` TEXT, PRIMARY KEY(`entry_id`, `person_id`), FOREIGN KEY(`entry_id`) REFERENCES `entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_entry_contacts_person_id` ON `entry_contacts` (`person_id`)",
        "CREATE TABLE IF NOT EXISTS `entry_mentions` (`entry_id` INTEGER NOT NULL, `person_id` INTEGER NOT NULL, PRIMARY KEY(`entry_id`, `person_id`), FOREIGN KEY(`entry_id`) REFERENCES `entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_entry_mentions_person_id` ON `entry_mentions` (`person_id`)",
        "CREATE TABLE IF NOT EXISTS `entry_contexts` (`entry_id` INTEGER NOT NULL, `kind` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`entry_id`, `kind`, `value`), FOREIGN KEY(`entry_id`) REFERENCES `entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
        "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '3b19c743ac3b9746888189c8588b47c7')",
    )

    /** Writes a full version 1 database encrypted with the app's real key, as the previous build left it. */
    private fun createEncryptedV1() {
        System.loadLibrary("sqlcipher")
        val file = context.getDatabasePath(LATTICE_DATABASE_NAME).also { it.parentFile?.mkdirs() }
        val v1 = net.zetetic.database.sqlcipher.SQLiteDatabase.openOrCreateDatabase(
            file.path, DatabaseKeyStore(context).passphrase(), null, null, null,
        )
        v1.use { db ->
            v1Schema.forEach { db.execSQL(it) }
            db.execSQL(
                "INSERT INTO entries (id, kind, occurred_at, local_date, text, created_at, updated_at) " +
                    "VALUES (7, 'entry', 1, '2026-01-01', 'from v1', 1, 1)",
            )
            db.execSQL("INSERT INTO people (id, display_name, created_at, archived) VALUES (3, 'Sam', 5, 0)")
            db.execSQL("INSERT INTO person_handles (handle, person_id, is_primary) VALUES ('sam', 3, 1)")
            db.execSQL("INSERT INTO entry_contacts (entry_id, person_id, mode) VALUES (7, 3, 'call')")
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

        val people = db.useReaderConnection { c ->
            c.usePrepared(
                "SELECT p.display_name, h.handle, c.entry_id, c.mode FROM people p " +
                    "JOIN person_handles h ON h.person_id = p.id JOIN entry_contacts c ON c.person_id = p.id",
            ) { s -> buildList { while (s.step()) add(listOf(s.getText(0), s.getText(1), s.getLong(2), s.getText(3))) } }
        }
        assertEquals(listOf(listOf<Any>("Sam", "sam", 7L, "call")), people)
    }
}
