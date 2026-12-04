package com.lattice.core.data.db

import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.room.execSQL
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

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
            c.usePrepared("PRAGMA foreign_keys") { it.step(); it.getLong(0) }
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
}
