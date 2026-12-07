package com.lattice.core.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import org.junit.Rule
import java.io.File
import kotlin.io.path.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

class MigrationTest {

    private val dbFile = File(createTempDirectory("lattice-migration").toFile(), "lattice.db")

    @get:Rule
    val helper = MigrationTestHelper(
        schemaDirectoryPath = Path("schemas"),
        databasePath = dbFile.toPath(),
        driver = BundledSQLiteDriver(),
        databaseClass = LatticeDatabase::class,
        databaseFactory = { LatticeDatabaseConstructor.initialize() },
    )

    private fun SQLiteConnection.rows(sql: String, read: (androidx.sqlite.SQLiteStatement) -> List<Any?>): List<List<Any?>> =
        prepare(sql).use { s -> buildList { while (s.step()) add(read(s)) } }

    @Test
    fun migratesV1WithDataIntact() {
        helper.createDatabase(1).use { c ->
            c.execSQL(
                "INSERT INTO entries (id, kind, occurred_at, local_date, text, created_at, updated_at) " +
                    "VALUES (1, 'entry', 1000, '2026-01-01', 'saw @sam', 1000, 1000)",
            )
            c.execSQL("INSERT INTO people (id, display_name, created_at, archived) VALUES (1, 'Sam', 5, 0)")
            c.execSQL("INSERT INTO person_handles (handle, person_id, is_primary) VALUES ('sam', 1, 1)")
            c.execSQL("INSERT INTO entry_contacts (entry_id, person_id, mode) VALUES (1, 1, 'call')")
            c.execSQL("INSERT INTO entry_mentions (entry_id, person_id) VALUES (1, 1)")
        }

        helper.runMigrationsAndValidate(2, listOf(MIGRATION_1_2)).use { c ->
            assertEquals(
                listOf(listOf<Any?>(1L, "entry", 1000L, "2026-01-01", "saw @sam")),
                c.rows("SELECT id, kind, occurred_at, local_date, text FROM entries") {
                    listOf(it.getLong(0), it.getText(1), it.getLong(2), it.getText(3), it.getText(4))
                },
            )
            assertEquals(
                listOf(listOf<Any?>(1L, "Sam", 5L, 0L)),
                c.rows("SELECT id, display_name, created_at, archived FROM people") {
                    listOf(it.getLong(0), it.getText(1), it.getLong(2), it.getLong(3))
                },
            )
            assertEquals(
                listOf(listOf<Any?>("sam", 1L, 1L)),
                c.rows("SELECT handle, person_id, is_primary FROM person_handles") {
                    listOf(it.getText(0), it.getLong(1), it.getLong(2))
                },
            )
            assertEquals(
                listOf(listOf<Any?>(1L, 1L, "call")),
                c.rows("SELECT entry_id, person_id, mode FROM entry_contacts") {
                    listOf(it.getLong(0), it.getLong(1), it.getText(2))
                },
            )
            assertEquals(
                listOf(listOf<Any?>(1L, 1L)),
                c.rows("SELECT entry_id, person_id FROM entry_mentions") { listOf(it.getLong(0), it.getLong(1)) },
            )
        }
    }

    @Test
    fun migrationSeedsBuiltIns() {
        helper.createDatabase(1).close()
        helper.runMigrationsAndValidate(2, listOf(MIGRATION_1_2)).use { c ->
            assertEquals(
                listOf(
                    listOf<Any?>("notes", "Notes", 0L),
                    listOf<Any?>("likes", "Likes", 1L),
                    listOf<Any?>("dislikes", "Dislikes", 2L),
                ),
                c.rows("SELECT builtin_key, name, sort_order FROM detail_categories ORDER BY sort_order") {
                    listOf(it.getText(0), it.getText(1), it.getLong(2))
                },
            )
            assertEquals(
                listOf(
                    listOf<Any?>("family", "Family", 0L),
                    listOf<Any?>("friend", "Friend", 1L),
                    listOf<Any?>("work", "Work", 2L),
                ),
                c.rows("SELECT builtin_key, name, sort_order FROM relationship_labels ORDER BY sort_order") {
                    listOf(it.getText(0), it.getText(1), it.getLong(2))
                },
            )
        }
    }

    @Test
    fun migrate2To3CreatesEntryPhotos() {
        helper.createDatabase(2).use { c ->
            c.execSQL(
                "INSERT INTO entries (id, kind, occurred_at, local_date, text, created_at, updated_at) " +
                    "VALUES (1, 'entry', 1000, '2026-01-01', 'hi', 1000, 1000)",
            )
        }

        helper.runMigrationsAndValidate(3, listOf(MIGRATION_2_3)).use { c ->
            c.execSQL("PRAGMA foreign_keys = ON")
            c.execSQL(
                "INSERT INTO entry_photos (entry_id, file_name, position, width, height, added_at) " +
                    "VALUES (1, 'a.jpg', 0, 640, 480, 2000)",
            )
            assertEquals(
                listOf(listOf<Any?>(1L, "a.jpg", 0L, 640L, 480L, 2000L)),
                c.rows("SELECT entry_id, file_name, position, width, height, added_at FROM entry_photos") {
                    listOf(it.getLong(0), it.getText(1), it.getLong(2), it.getLong(3), it.getLong(4), it.getLong(5))
                },
            )
            c.execSQL("DELETE FROM entries WHERE id = 1")
            assertEquals(
                emptyList<List<Any?>>(),
                c.rows("SELECT id FROM entry_photos") { listOf(it.getLong(0)) },
            )
        }
    }
}
