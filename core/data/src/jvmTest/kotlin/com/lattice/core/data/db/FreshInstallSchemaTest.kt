package com.lattice.core.data.db

import androidx.room.execSQL
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import com.lattice.core.data.db.entities.EntryPhotoEntity
import com.lattice.core.data.db.entities.PersonPhotoEntity
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class FreshInstallSchemaTest {

    private lateinit var db: LatticeDatabase

    @BeforeTest
    fun setUp() {
        db = inMemoryTestDb()
    }

    @AfterTest
    fun tearDown() {
        db.close()
    }

    @Test
    fun foreignKeysAreOn() = runBlocking {
        val value = db.useReaderConnection { c ->
            c.usePrepared("PRAGMA foreign_keys") {
                it.step()
                it.getLong(0)
            }
        }
        assertEquals(1L, value)
    }

    @Test
    fun seedsTwelveTrackersInBoardOrder() = runBlocking {
        data class Row(val tag: String, val kind: String, val unit: String?, val onBoard: Long)
        val rows = db.useReaderConnection { c ->
            c.usePrepared("SELECT tag, kind, unit, on_board FROM trackers ORDER BY board_order") { s ->
                buildList {
                    while (s.step()) {
                        add(Row(s.getText(0), s.getText(1), if (s.isNull(2)) null else s.getText(2), s.getLong(3)))
                    }
                }
            }
        }
        val expected = listOf(
            Row("sleep", "value", "h", 1), Row("coffee", "count", null, 1), Row("alcohol", "count", null, 1),
            Row("exercise", "toggle", null, 1), Row("walk", "toggle", null, 1), Row("outside", "toggle", null, 1),
            Row("work", "toggle", null, 1), Row("reading", "toggle", null, 1), Row("gaming", "toggle", null, 1),
            Row("cooking", "toggle", null, 1), Row("cleaning", "toggle", null, 1), Row("meds", "toggle", null, 1),
        )
        assertEquals(expected, rows)
    }

    @Test
    fun entryContactForMissingEntryFails() {
        val e = assertFailsWith<Exception> {
            runBlocking {
                db.useWriterConnection { c ->
                    c.execSQL("INSERT INTO people (display_name, created_at, archived) VALUES ('A', 0, 0)")
                    c.execSQL("INSERT INTO entry_contacts (entry_id, person_id, mode) VALUES (999, 1, NULL)")
                }
            }
        }
        assertTrue(e.message.orEmpty().contains("FOREIGN KEY"), e.message)
    }

    @Test
    fun deletingReferencedTrackerFails() {
        val e = assertFailsWith<Exception> {
            runBlocking {
                db.useWriterConnection { c ->
                    c.execSQL(
                        "INSERT INTO entries (kind, occurred_at, local_date, text, created_at, updated_at) " +
                            "VALUES ('checkin', 0, '2026-01-01', '', 0, 0)",
                    )
                    c.execSQL("INSERT INTO tracker_events (entry_id, tracker_id, value, source) VALUES (1, 1, NULL, 'tap')")
                    c.execSQL("DELETE FROM trackers WHERE id = 1")
                }
            }
        }
        assertTrue(e.message.orEmpty().contains("FOREIGN KEY"), e.message)
    }

    private suspend fun rows(sql: String, read: (androidx.sqlite.SQLiteStatement) -> List<Any?>): List<List<Any?>> =
        db.useReaderConnection { c -> c.usePrepared(sql) { s -> buildList { while (s.step()) add(read(s)) } } }

    private suspend fun count(table: String): Long =
        db.useReaderConnection { c ->
            c.usePrepared("SELECT COUNT(*) FROM $table") {
                it.step()
                it.getLong(0)
            }
        }

    @Test
    fun seedsBuiltInCategoriesAndLabels() = runBlocking {
        assertEquals(
            listOf(
                listOf<Any?>("notes", "Notes", 0L),
                listOf<Any?>("likes", "Likes", 1L),
                listOf<Any?>("dislikes", "Dislikes", 2L),
            ),
            rows("SELECT builtin_key, name, sort_order FROM detail_categories ORDER BY sort_order") {
                listOf(it.getText(0), it.getText(1), it.getLong(2))
            },
        )
        assertEquals(
            listOf(
                listOf<Any?>("family", "Family", 0L),
                listOf<Any?>("friend", "Friend", 1L),
                listOf<Any?>("work", "Work", 2L),
            ),
            rows("SELECT builtin_key, name, sort_order FROM relationship_labels ORDER BY sort_order") {
                listOf(it.getText(0), it.getText(1), it.getLong(2))
            },
        )
    }

    @Test
    fun deletingEntryNullsDetailSource() = runBlocking {
        db.useWriterConnection { c ->
            c.execSQL(
                "INSERT INTO entries (id, kind, occurred_at, local_date, text, created_at, updated_at) " +
                    "VALUES (1, 'entry', 0, '2026-01-01', 'x', 0, 0)",
            )
            c.execSQL("INSERT INTO people (id, display_name, created_at, archived) VALUES (1, 'A', 0, 0)")
            c.execSQL(
                "INSERT INTO person_details (person_id, category_id, text, source_entry_id, created_at, updated_at) " +
                    "VALUES (1, 1, 'likes tea', 1, 0, 0)",
            )
            c.execSQL("DELETE FROM entries WHERE id = 1")
        }
        assertEquals(
            listOf(listOf<Any?>("likes tea", true)),
            rows("SELECT text, source_entry_id IS NULL FROM person_details") {
                listOf(it.getText(0), it.getLong(1) == 1L)
            },
        )
    }

    @Test
    fun deletingPersonCascadesMemory() = runBlocking {
        db.useWriterConnection { c ->
            c.execSQL("INSERT INTO people (id, display_name, created_at, archived) VALUES (1, 'A', 0, 0), (2, 'B', 0, 0)")
            c.execSQL("INSERT INTO person_details (person_id, category_id, text, created_at, updated_at) VALUES (1, 1, 't', 0, 0)")
            c.execSQL(
                "INSERT INTO person_dates (person_id, label, month, day, year, repeats_yearly, heads_up_days, created_at) " +
                    "VALUES (1, 'Birthday', 3, 4, NULL, 1, 3, 0)",
            )
            c.execSQL(
                "INSERT INTO gifts (person_id, text, occasion, status, bought_on, given_on, created_at, updated_at) " +
                    "VALUES (1, 'book', NULL, 'idea', NULL, NULL, 0, 0)",
            )
            c.execSQL("INSERT INTO person_labels (person_id, label_id) VALUES (1, 1)")
            c.execSQL("INSERT INTO person_links (person_a, person_b, label_a_to_b, label_b_to_a) VALUES (1, 2, 'sister', 'brother')")
            c.execSQL("INSERT INTO stay_in_touch (person_id, every_weeks, enabled_at) VALUES (1, 4, 0)")
            c.execSQL("DELETE FROM people WHERE id = 1")
        }
        for (table in listOf("person_details", "person_dates", "gifts", "person_labels", "person_links", "stay_in_touch")) {
            assertEquals(0L, count(table), table)
        }
        assertEquals(3L, count("detail_categories"))
        assertEquals(3L, count("relationship_labels"))
    }

    @Test
    fun databaseIsVersionThree() = runBlocking {
        val version = db.useReaderConnection { c ->
            c.usePrepared("PRAGMA user_version") {
                it.step()
                it.getLong(0)
            }
        }
        assertEquals(3L, version)
    }

    @Test
    fun namesInUseCoverBothTables() = runBlocking {
        db.useWriterConnection { c ->
            c.execSQL(
                "INSERT INTO entries (id, kind, occurred_at, local_date, text, created_at, updated_at) " +
                    "VALUES (1, 'entry', 0, '2026-01-01', 'x', 0, 0)",
            )
            c.execSQL("INSERT INTO people (id, display_name, created_at, archived) VALUES (1, 'A', 0, 0)")
        }
        val dao = db.photoDao()
        dao.insertAll(listOf(EntryPhotoEntity(entryId = 1, fileName = "entry-file", position = 0, width = 5, height = 5, addedAt = 0)))
        dao.putPersonPhoto(PersonPhotoEntity(personId = 1, fileName = "person-file", width = 8, height = 8))
        assertEquals(setOf("entry-file", "person-file"), dao.allFileNames().toSet())
        assertEquals(2, dao.count())
        assertEquals(1, dao.personPhotoCount())
        assertEquals("person-file", dao.personPhoto(1)?.fileName)
        assertEquals(null, dao.personPhoto(2))
    }

    @Test
    fun aPersonsPhotoGoesWithThePerson() = runBlocking {
        db.useWriterConnection { c ->
            c.execSQL("INSERT INTO people (id, display_name, created_at, archived) VALUES (1, 'A', 0, 0)")
        }
        db.photoDao().putPersonPhoto(PersonPhotoEntity(personId = 1, fileName = "person-file", width = 8, height = 8))
        db.useWriterConnection { c -> c.execSQL("DELETE FROM people WHERE id = 1") }
        assertEquals(0, db.photoDao().personPhotoCount())
    }

    @Test
    fun aPhotoForAMissingPersonFails() {
        val e = assertFailsWith<Exception> {
            runBlocking { db.photoDao().putPersonPhoto(PersonPhotoEntity(personId = 9, fileName = "f", width = 8, height = 8)) }
        }
        assertTrue(e.message.orEmpty().contains("FOREIGN KEY"), e.message)
    }
}
