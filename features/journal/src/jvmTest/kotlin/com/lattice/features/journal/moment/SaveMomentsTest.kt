package com.lattice.features.journal.moment

import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.MomentLine
import com.lattice.core.data.settings.ReminderScheduleException
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** The save moment's data side (#125): the line, the once-only offer and its answers. */
class SaveMomentsTest {
    private val clock = FixedAppClock(Instant.parse("2026-12-16T21:47:00Z"))
    private val db = inMemoryLatticeDatabase()
    private val journal = JournalRepository(db, clock, InMemoryPhotoStore())
    private val reminders = InMemoryReminderSettings()
    private val moments = SaveMoments(journal, reminders, clock)

    private fun checkIn(): Long = runBlocking {
        (journal.saveCheckIn(CheckInDraft(Mood(0.5, null), emptyList(), emptyList(), "")) as DataResult.Success).data
    }

    @Test fun itCarriesTheEntryAndItsLine() = runBlocking {
        val id = checkIn()
        val m = moments.build(id, Face.GOOD, null, clock.now())
        assertEquals(Face.GOOD, m.face)
        assertEquals(LocalDateTime(2026, 12, 16, 21, 47), m.at)
        assertEquals(MomentLine.ThisWeek(EntryKind.CHECKIN, 1), m.line)
        db.close()
    }

    /** A read that fails (here: a table it needs is gone) leaves the line out, never the moment. */
    @Test fun aFailedLineReadStillBuildsTheMoment() = runBlocking {
        val id = checkIn()
        db.useWriterConnection { it.execSQL("ALTER TABLE trackers RENAME TO trackers_gone") }
        val m = moments.build(id, Face.GOOD, null, clock.now())
        assertNull(m.line)
        assertEquals(Face.GOOD, m.face)
        db.close()
    }

    @Test fun theOfferIsMadeOnceWhileTheReminderIsOff() = runBlocking {
        val id = checkIn()
        assertTrue(moments.build(id, Face.GOOD, null, clock.now()).offer)
        moments.notNow()
        assertTrue(reminders.checkInOffered.first())
        assertFalse(reminders.checkInEnabled.first())
        assertFalse(moments.build(id, Face.GOOD, null, clock.now()).offer)
        db.close()
    }

    @Test fun noOfferWhileTheReminderIsOn() = runBlocking {
        reminders.setCheckInEnabled(true)
        assertFalse(moments.build(checkIn(), Face.GOOD, null, clock.now()).offer)
        db.close()
    }

    @Test fun remindMeTurnsItOnAtTheRoundedTime() = runBlocking {
        moments.remindMe(moments.build(checkIn(), Face.GOOD, null, clock.now()))
        assertEquals(21 * 60 + 45, reminders.checkInMinute.first())
        assertTrue(reminders.checkInEnabled.first())
        assertTrue(reminders.checkInOffered.first())
        db.close()
    }

    @Test fun roundingStaysInTheDay() {
        assertEquals(21 * 60 + 50, roundedMinute(LocalDateTime(2026, 12, 16, 21, 48)))
        assertEquals(0, roundedMinute(LocalDateTime(2026, 12, 16, 0, 2)))
        assertEquals(23 * 60 + 55, roundedMinute(LocalDateTime(2026, 12, 16, 23, 58)))
    }

    /** "Around this time tomorrow" means the time of the save, even for a backdated entry (#138 review). */
    @Test fun remindMeUsesTheSaveTimeNotTheEntrys() = runBlocking {
        moments.remindMe(moments.build(checkIn(), Face.GOOD, null, clock.now()))
        assertEquals(21 * 60 + 45, reminders.checkInMinute.first())
        db.close()
    }

    /** A reschedule failure after the minute is kept must not skip turning the reminder on (#138 review). */
    @Test fun aSchedulingFailureStillTurnsItOn() = runBlocking {
        val flaky = object : ReminderSettings by reminders {
            override suspend fun setCheckInMinute(minute: Int) {
                reminders.setCheckInMinute(minute)
                throw ReminderScheduleException(IllegalStateException("enqueue failed"))
            }
        }
        SaveMoments(journal, flaky, clock).let { it.remindMe(it.build(checkIn(), Face.GOOD, null, clock.now())) }
        assertTrue(reminders.checkInEnabled.first())
        assertTrue(reminders.checkInOffered.first())
        db.close()
    }

    /** The offer waits for an answer: the reminder is set from the save, not from the tap (#140 review). */
    @Test fun remindMeUsesTheSaveTimeNotTheAnswerTime() = runBlocking {
        val moment = moments.build(checkIn(), Face.GOOD, null, clock.now())
        val later = FixedAppClock(Instant.parse("2026-12-16T22:31:00Z"))
        SaveMoments(journal, reminders, later).remindMe(moment)
        assertEquals(21 * 60 + 45, reminders.checkInMinute.first())
        db.close()
    }

    /** The moment names the time the entry was stored with, not the time its save began (#140 review). */
    @Test fun theMomentUsesTheStoredTime() = runBlocking {
        val id = checkIn()
        val m = moments.build(id, Face.GOOD, null, Instant.parse("2026-12-16T21:40:00Z"))
        assertEquals(LocalDateTime(2026, 12, 16, 21, 47), m.at)
        db.close()
    }

    /** A minute that could not be stored leaves the reminder off, and the offer comes back (#140 review). */
    @Test fun aFailedMinuteWriteLeavesItOffAndAsksAgain() = runBlocking {
        val broken = object : ReminderSettings by reminders {
            override suspend fun setCheckInMinute(minute: Int) = throw IllegalStateException("disk full")
        }
        SaveMoments(journal, broken, clock).let { it.remindMe(it.build(checkIn(), Face.GOOD, null, clock.now())) }
        assertFalse(reminders.checkInEnabled.first())
        assertFalse(reminders.checkInOffered.first())
        db.close()
    }

    /** Cancellation from inside a settings write is never logged away as a settings failure (#140 review). */
    @Test fun cancellationFromASettingsWriteIsRethrown() = runBlocking {
        val cancelled = object : ReminderSettings by reminders {
            override suspend fun setCheckInMinute(minute: Int) = throw CancellationException("gone")
        }
        val m = moments.build(checkIn(), Face.GOOD, null, clock.now())
        assertFailsWith<CancellationException> { SaveMoments(journal, cancelled, clock).remindMe(m) }
        assertFalse(reminders.checkInEnabled.first())
        db.close()
    }
}
