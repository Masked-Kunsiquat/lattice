package com.lattice.core.data.repository

import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class TrackerRepositoryTest {

    private lateinit var f: RepoFixture
    private val trackers get() = f.trackers

    @BeforeTest
    fun setUp() {
        f = RepoFixture()
    }

    @AfterTest
    fun tearDown() = f.close()

    // --- Brief tests ---

    @Test fun reorderPersists() = runTest {
        val ids = trackers.board().first().map { it.id }
        assertEquals(12, ids.size)
        trackers.reorder(ids.reversed())
        assertEquals(ids.reversed(), trackers.board().first().map { it.id })
    }

    @Test fun archivedTrackerLeavesBoardButKeepsHistory() = runTest {
        val walkId = f.trackerId("walk")
        val entryId = ok(f.journal.saveCheckIn(CheckInDraft(Mood(0.0, null), listOf(TrackerTap(walkId, null)), emptyList(), "")))
        ok(trackers.setArchived(walkId, true))
        assertFalse(trackers.board().first().any { it.id == walkId })
        assertTrue(trackers.all().first().single { it.id == walkId }.archived)
        val use = f.journal.timeline().first().single { it.id == entryId }.trackers.single()
        assertEquals("walk", use.tag)
        assertEquals("🚶", use.emoji)
    }

    // --- Additional coverage ---

    /** Nothing to archive is not a success (CodeRabbit on #214). */
    @Test fun archivingSomethingThatIsGoneIsAnError() = runTest {
        for (result in listOf(trackers.setArchived(9_999, true), f.people.setArchived(9_999, true))) {
            assertIs<AppError.DatabaseError.NotFound>(assertIs<DataResult.Error>(result).throwable)
        }
    }

    /** #207: a write or lookup the database refuses comes back as an error, never as an exception. */
    @Test fun aRefusedCallIsAnErrorNotAnException() = runTest {
        val walk = f.trackerId("walk")
        for (table in listOf("trackers", "people", "person_handles")) {
            f.db.useWriterConnection { it.execSQL("ALTER TABLE $table RENAME TO ${table}_gone") }
        }
        assertIs<DataResult.Error>(trackers.reorder(listOf(walk)))
        assertIs<DataResult.Error>(trackers.setArchived(walk, true))
        assertIs<DataResult.Error>(f.people.setArchived(1, true))
        assertIs<DataResult.Error>(f.journal.unknownHandles("@sam"))
    }

    @Test fun boardSkipsOffBoardTrackers() = runTest {
        val walk = trackers.all().first().single { it.tag == "walk" }
        ok(trackers.upsert(walk.copy(onBoard = false)))
        assertFalse(trackers.board().first().any { it.tag == "walk" })
        assertTrue(trackers.all().first().any { it.tag == "walk" })
    }

    @Test fun upsertInsertsNewAndUpdatesExisting() = runTest {
        val id = ok(trackers.upsert(tea()))
        val tea = trackers.all().first().single { it.tag == "tea" }
        assertEquals(tea.id, id)
        assertEquals(id, ok(trackers.upsert(tea.copy(label = "Green tea"))))
        assertEquals("Green tea", trackers.all().first().single { it.tag == "tea" }.label)
        assertEquals(13, trackers.all().first().size)
    }

    @Test fun upsertDuplicateTagIsTagTaken() = runTest {
        assertTaken(trackers.upsert(tea(tag = "walk")))
        assertTaken(trackers.upsert(tea(tag = " WALK ")))
        // Renaming an existing tracker onto another's tag is also rejected.
        val coffee = trackers.all().first().single { it.tag == "coffee" }
        assertTaken(trackers.upsert(coffee.copy(tag = "walk")))
        assertEquals(12, trackers.all().first().size)
    }

    @Test fun upsertInvalidTagOrLabelIsRefused() = runTest {
        assertInvalid(trackers.upsert(tea(tag = "deep work")), InputProblem.TRACKER_TAG_INVALID)
        assertInvalid(trackers.upsert(tea(tag = "")), InputProblem.TRACKER_TAG_INVALID)
        assertInvalid(trackers.upsert(tea(tag = "  ")), InputProblem.TRACKER_TAG_INVALID)
        assertInvalid(trackers.upsert(tea(tag = "deep-work")), InputProblem.TRACKER_TAG_INVALID)
        assertInvalid(trackers.upsert(tea(label = " ")), InputProblem.TRACKER_LABEL_BLANK)
        assertEquals(12, trackers.all().first().size)
    }

    @Test fun upsertMissingIdIsNotFound() = runTest {
        val r = trackers.upsert(tea().copy(id = 999))
        assertIs<AppError.DatabaseError.NotFound>(assertIs<DataResult.Error>(r).throwable)
    }

    private fun tea(tag: String = "Tea", label: String = "Tea") =
        TrackerEntity(tag = tag, label = label, emoji = "🍵", kind = TrackerKind.COUNT, onBoard = true, boardOrder = 50)

    private fun assertTaken(result: DataResult<*>) {
        assertIs<AppError.ValidationError.TagTaken>(assertIs<DataResult.Error>(result).throwable)
    }

    private fun assertInvalid(result: DataResult<*>, problem: InputProblem) {
        assertEquals(problem, assertIs<AppError.ValidationError.Refused>(assertIs<DataResult.Error>(result).throwable).problem)
    }

    @Test fun ensureTagsReturnsExistingAndCreatesMissing() = runTest {
        val walkId = f.trackerId("walk")
        val map = trackers.ensureTags(listOf("walk", "Sauna", "plunge"), valued = setOf("plunge"))
        assertEquals(walkId, map["walk"])
        val all = trackers.all().first()
        val sauna = all.single { it.tag == "sauna" }
        val plunge = all.single { it.tag == "plunge" }
        assertEquals(sauna.id, map["sauna"])
        assertEquals(plunge.id, map["plunge"])
        assertEquals(TrackerKind.TOGGLE, sauna.kind)
        assertEquals(TrackerKind.VALUE, plunge.kind)
        assertFalse(sauna.onBoard)
        assertFalse(plunge.onBoard)
        // Idempotent.
        assertEquals(map, trackers.ensureTags(listOf("walk", "sauna", "plunge")))
        assertEquals(14, trackers.all().first().size)
    }
}
