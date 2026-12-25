package com.lattice.core.data.db

import androidx.room.execSQL
import androidx.room.testing.MigrationTestHelper
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.Rule

class MigrationTest {
    private val file: File = File.createTempFile("lattice-migration", ".db").also {
        it.delete()
        it.deleteOnExit()
    }

    @get:Rule
    val helper = MigrationTestHelper(
        schemaDirectoryPath = Path("schemas"),
        databasePath = file.toPath(),
        driver = BundledSQLiteDriver(),
        databaseClass = LatticeDatabase::class,
    )

    private fun SQLiteConnection.insertEntry(text: String, at: Long) = execSQL(
        "INSERT INTO entries (kind, occurred_at, local_date, valence, energy, text, created_at, updated_at) " +
            "VALUES ('entry', $at, '2026-01-01', NULL, NULL, '$text', $at, $at)",
    )

    private fun SQLiteConnection.ids(match: String): List<Long> =
        prepare("SELECT rowid FROM entries_fts WHERE entries_fts MATCH ? ORDER BY rowid").use { s ->
            s.bindText(1, match)
            buildList { while (s.step()) add(s.getLong(0)) }
        }

    @Test
    fun bundledDriverHasFts4WithDiacriticFolding() {
        val c = BundledSQLiteDriver().open(":memory:")
        try {
            c.execSQL("CREATE VIRTUAL TABLE t USING fts4(x, tokenize=unicode61 \"remove_diacritics=2\")")
            c.execSQL("INSERT INTO t(x) VALUES ('Café')")
            val n = c.prepare("SELECT count(*) FROM t WHERE t MATCH 'cafe'").use {
                it.step()
                it.getLong(0)
            }
            assertEquals(1L, n)
        } finally {
            c.close()
        }
    }

    @Test
    fun migrationIndexesExistingEntries() {
        helper.createDatabase(1).use { c ->
            c.insertEntry("Long walk by the river", 1)
            c.insertEntry("Quiet evening", 2)
        }
        helper.runMigrationsAndValidate(2, listOf(MIGRATION_1_2)).use { c ->
            assertEquals(listOf(1L), c.ids("walk*"))
            assertEquals(listOf(2L), c.ids("quiet*"))
        }
    }

    @Test
    fun triggersKeepTheIndexAfterMigration() = runBlocking {
        helper.createDatabase(1).use { c -> c.insertEntry("Long walk by the river", 1) }
        // The production path: Room opens the version 1 file and runs the migration itself.
        val db = getDatabaseBuilder(file).build()
        try {
            db.useWriterConnection { t ->
                t.execSQL("UPDATE entries SET text = 'Morning swim' WHERE id = 1")
                t.execSQL(
                    "INSERT INTO entries (kind, occurred_at, local_date, text, created_at, updated_at) VALUES ('entry', 2, '2026-01-01', 'Another swim', 2, 2)",
                )
            }
            db.useReaderConnection { r ->
                r.usePrepared("SELECT rowid FROM entries_fts WHERE entries_fts MATCH 'walk*'") { s -> assertEquals(false, s.step()) }
                val swims = r.usePrepared("SELECT rowid FROM entries_fts WHERE entries_fts MATCH 'swim*' ORDER BY rowid") { s ->
                    buildList { while (s.step()) add(s.getLong(0)) }
                }
                assertEquals(listOf(1L, 2L), swims)
            }
            db.useWriterConnection { t -> t.execSQL("DELETE FROM entries WHERE id = 1") }
            val left = db.useReaderConnection { r ->
                r.usePrepared("SELECT rowid FROM entries_fts WHERE entries_fts MATCH 'swim*'") { s -> buildList { while (s.step()) add(s.getLong(0)) } }
            }
            assertEquals(listOf(2L), left)
        } finally {
            db.close()
        }
    }

    private fun SQLiteConnection.count(table: String): Long =
        prepare("SELECT COUNT(*) FROM $table").use {
            it.step()
            it.getLong(0)
        }

    @Test
    fun versionTwoBecomesThree() {
        helper.createDatabase(2).use { c ->
            c.insertEntry("Long walk by the river", 1)
            c.execSQL("INSERT INTO people (id, display_name, created_at, archived) VALUES (1, 'Sam', 0, 0)")
            c.execSQL(
                "INSERT INTO entry_photos (entry_id, file_name, position, width, height, added_at) " +
                    "VALUES (1, 'entry-photo', 0, 10, 10, 0)",
            )
        }
        helper.runMigrationsAndValidate(3, listOf(MIGRATION_2_3)).use { c ->
            assertEquals(1L, c.count("entries"))
            assertEquals(1L, c.count("people"))
            assertEquals(1L, c.count("entry_photos"))
            assertEquals(0L, c.count("person_photos"))
            assertEquals(listOf(1L), c.ids("walk*"))
        }
    }

    @Test
    fun aVersionOneJournalReachesThree() = runBlocking {
        helper.createDatabase(1).use { c ->
            c.insertEntry("Long walk by the river", 1)
            c.execSQL("INSERT INTO people (id, display_name, created_at, archived) VALUES (1, 'Sam', 0, 0)")
        }
        val db = getDatabaseBuilder(file).build()
        try {
            val version = db.useReaderConnection { c ->
                c.usePrepared("PRAGMA user_version") {
                    it.step()
                    it.getLong(0)
                }
            }
            assertEquals(3L, version)
            db.useWriterConnection { t ->
                t.execSQL("INSERT INTO person_photos (person_id, file_name, width, height) VALUES (1, 'a-photo', 1024, 1024)")
            }
            val photos = db.useReaderConnection { r ->
                r.usePrepared("SELECT COUNT(*) FROM person_photos") {
                    it.step()
                    it.getLong(0)
                }
            }
            assertEquals(1L, photos)
            val matches = db.useReaderConnection { r ->
                r.usePrepared("SELECT rowid FROM entries_fts WHERE entries_fts MATCH 'walk*'") { s -> buildList { while (s.step()) add(s.getLong(0)) } }
            }
            assertEquals(listOf(1L), matches)
        } finally {
            db.close()
        }
    }
}
