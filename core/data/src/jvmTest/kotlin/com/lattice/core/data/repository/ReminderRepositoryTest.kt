package com.lattice.core.data.repository

import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.reminders.dateKey
import com.lattice.core.data.reminders.touchKey
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class ReminderRepositoryTest {
    private lateinit var f: RepoFixture
    private val repo get() = f.reminders
    private var sam = 0L

    @BeforeTest
    fun setUp() = runTest {
        f = RepoFixture()
        sam = ok(f.people.create("Sam", "sam"))
    }

    @AfterTest
    fun tearDown() = f.close()

    private suspend fun lastWith() = repo.stayInTouch(sam).first()?.lastWith

    @Test fun mentionDoesNotResetTouch() = runTest {
        ok(repo.setStayInTouch(sam, 3))
        ok(f.journal.saveEntry(null, EntryDraft("Saw @sam", null, NOON)))
        assertNull(lastWith())
    }

    @Test fun withResetsTouchByEntryDate() = runTest {
        ok(repo.setStayInTouch(sam, 3))
        val old = fixedClockRepo(Instant.parse("2026-11-28T10:00:00Z"))
        ok(old.saveCheckIn(CheckInDraft(Mood(0.0, null), emptyList(), listOf(WithPerson(sam, ContactMode.IN_PERSON)), "")))
        assertEquals(LocalDate(2026, 11, 28), lastWith())
        val view = repo.stayInTouch(sam).first()!!
        assertEquals(LocalDate(2026, 12, 19), view.dueOn)
    }

    private fun fixedClockRepo(at: Instant) = JournalRepository(f.db, com.lattice.core.data.time.FixedAppClock(at), InMemoryPhotoStore())

    @Test fun stayInTouchOffReturnsNull() = runTest {
        assertNull(repo.stayInTouch(sam).first())
        ok(repo.setStayInTouch(sam, 2))
        ok(repo.setStayInTouch(sam, null))
        assertNull(repo.stayInTouch(sam).first())
    }

    @Test fun snoozeOfDeletedItemIsNoOp() = runTest {
        ok(repo.snooze(dateKey(999), 1))
        ok(repo.snooze(touchKey(sam), 1))
        assertEquals(0, f.db.reminderDao().snoozesNow().size)
    }

    @Test fun snoozeNeedsAtLeastOneDay() = runTest {
        ok(repo.setStayInTouch(sam, 1))
        assertEquals(
            InputProblem.SNOOZE_TOO_SHORT,
            assertIs<AppError.ValidationError.Refused>(assertIs<DataResult.Error>(repo.snooze(touchKey(sam), 0)).throwable).problem,
        )
        assertIs<DataResult.Error>(repo.snooze(touchKey(sam), -3))
        assertEquals(0, f.db.reminderDao().snoozesNow().size)
    }

    @Test fun sweepDropsOrphanAndPastSnoozes() = runTest {
        ok(repo.setStayInTouch(sam, 3))
        val other = ok(f.people.create("Jo", "jo"))
        ok(repo.setStayInTouch(other, 3))
        ok(repo.snooze(touchKey(sam), 1))
        ok(repo.snooze(touchKey(other), 7))
        // past snooze, written directly
        f.db.reminderDao().upsertSnooze(com.lattice.core.data.db.entities.SnoozeEntity(touchKey(sam), "2026-12-03"))
        f.db.reminderDao().deleteStayInTouch(other)
        assertEquals(2, ok(repo.sweepSnoozes()))
        assertEquals(0, f.db.reminderDao().snoozesNow().size)
    }

    @Test fun stayInTouchRange() = runTest {
        for (bad in listOf(0, 53, -1)) {
            val e = assertIs<DataResult.Error>(repo.setStayInTouch(sam, bad))
            assertEquals(InputProblem.STAY_IN_TOUCH_RANGE, assertIs<AppError.ValidationError.Refused>(e.throwable).problem)
        }
        ok(repo.setStayInTouch(sam, 1))
        ok(repo.setStayInTouch(sam, 52))
    }

    @Test fun enabledAtKeptOnEdit() = runTest {
        ok(repo.setStayInTouch(sam, 2))
        val before = f.db.reminderDao().getStayInTouch(sam)!!.enabledAt
        assertEquals(NOON.toEpochMilliseconds(), before)
        val edited = ReminderRepository(f.db, com.lattice.core.data.time.FixedAppClock(Instant.parse("2026-12-10T12:00:00Z")))
        ok(edited.setStayInTouch(sam, 5))
        val row = f.db.reminderDao().getStayInTouch(sam)!!
        assertEquals(5, row.everyWeeks)
        assertEquals(before, row.enabledAt)
    }

    @Test fun entriesTodayCountsByLocalDate() = runTest {
        assertEquals(0, ok(repo.entriesToday()))
        ok(f.journal.saveEntry(null, EntryDraft("hi", null, NOON)))
        assertEquals(1, ok(repo.entriesToday()))
    }

    @Test fun todayPlanHasDueTouchWithOpener() = runTest {
        ok(repo.setStayInTouch(sam, 1))
        val likes = f.memory.categories().first().first { it.builtinKey == "likes" }.id
        ok(f.memory.addDetail(sam, likes, "loves figs"))
        val later = PersonMemoryRepository(f.db, com.lattice.core.data.time.FixedAppClock(Instant.parse("2026-12-04T13:00:00Z")))
        ok(later.addDetail(sam, likes, "plays chess"))
        val late = ReminderRepository(f.db, com.lattice.core.data.time.FixedAppClock(Instant.parse("2026-12-12T12:00:00Z")))
        val item = assertIs<com.lattice.core.data.reminders.TouchItem>(ok(late.planNow()).items.single())
        assertEquals("plays chess", item.opener) // the newest detail opens the conversation
        assertEquals(0, ok(repo.planNow()).items.size)
    }
}
