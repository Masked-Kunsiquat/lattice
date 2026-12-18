package com.lattice.core.data.repository

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.inMemoryTestDb
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/** A clock the test moves from day to day. */
private class DayClock : AppClock {
    var instant: Instant = at(LocalDate(2026, 12, 16))
    override fun now(): Instant = instant
    override fun timeZone(): TimeZone = TimeZone.UTC
}

private fun at(date: LocalDate, hour: Int = 20): Instant = date.atTime(hour, 0).toInstant(TimeZone.UTC)

/** The save moment's one true line (#125): a gap, then a run, then this week's count. */
class MomentLineTest {
    private val clock = DayClock()
    private val db = inMemoryTestDb()
    private val journal = JournalRepository(db, clock, InMemoryPhotoStore())
    private val trackers = TrackerRepository(db)

    @AfterTest fun close() = db.close()

    private suspend fun tracker(tag: String) = trackers.all().first().single { it.tag == tag }.id

    /** A check-in on [date] with [taps], as [JournalRepository.saveCheckIn] writes one at now. */
    private suspend fun checkIn(date: LocalDate, vararg taps: Long): Long {
        clock.instant = at(date)
        return ok(journal.saveCheckIn(CheckInDraft(Mood(0.5, null), taps.map { TrackerTap(it, 7.0) }, emptyList(), "")))
    }

    private suspend fun entry(date: LocalDate, text: String = "a note"): Long {
        clock.instant = at(date)
        return ok(journal.saveEntry(null, EntryDraft(text, null, at(date))))
    }

    private fun dec(day: Int) = LocalDate(2026, 12, day)

    @Test fun aGapOfThreeDaysWelcomesBack() = runTest {
        checkIn(dec(1))
        val id = checkIn(dec(4))
        assertEquals(MomentLine.WelcomeBack(3), ok(journal.momentLine(id)))
    }

    @Test fun aGapOfTwoDaysFallsThrough() = runTest {
        checkIn(dec(2))
        val id = checkIn(dec(4))
        assertEquals(MomentLine.ThisWeek(EntryKind.CHECKIN, 2), ok(journal.momentLine(id)))
    }

    @Test fun theFirstEntryCountsTheWeek() = runTest {
        val id = checkIn(dec(16))
        assertEquals(MomentLine.ThisWeek(EntryKind.CHECKIN, 1), ok(journal.momentLine(id)))
    }

    @Test fun aTappedTrackerOnThreeDaysRuns() = runTest {
        val sleep = tracker("sleep")
        checkIn(dec(14), sleep)
        checkIn(dec(15), sleep)
        val id = checkIn(dec(16), sleep)
        assertEquals(MomentLine.Running("😴", "Sleep", 3), ok(journal.momentLine(id)))
    }

    /** A run counts any event that day, a #tag in an entry's text too, but only for a tracker tapped now. */
    @Test fun aRunCountsTextEventsOnEarlierDays() = runTest {
        val walk = tracker("walk")
        entry(dec(14), "#walk")
        entry(dec(15), "#walk")
        val id = checkIn(dec(16), walk)
        assertEquals(MomentLine.Running("🚶", "Walk", 3), ok(journal.momentLine(id)))
    }

    @Test fun aRunMustIncludeThisCheckInsTap() = runTest {
        val sleep = tracker("sleep")
        checkIn(dec(14), sleep)
        checkIn(dec(15), sleep)
        val id = checkIn(dec(16))
        entry(dec(16), "#sleep(7)")
        assertEquals(MomentLine.ThisWeek(EntryKind.CHECKIN, 3), ok(journal.momentLine(id)))
    }

    @Test fun aBrokenRunIsNotMentioned() = runTest {
        val sleep = tracker("sleep")
        checkIn(dec(13), sleep)
        checkIn(dec(14), sleep)
        checkIn(dec(15))
        val id = checkIn(dec(16), sleep)
        assertEquals(MomentLine.ThisWeek(EntryKind.CHECKIN, 3), ok(journal.momentLine(id)))
    }

    @Test fun theLongestRunWins() = runTest {
        val sleep = tracker("sleep")
        val walk = tracker("walk")
        checkIn(dec(12), walk)
        checkIn(dec(13), walk)
        checkIn(dec(14), sleep, walk)
        checkIn(dec(15), sleep, walk)
        val id = checkIn(dec(16), sleep, walk)
        assertEquals(MomentLine.Running("🚶", "Walk", 5), ok(journal.momentLine(id)))
    }

    @Test fun aTieGoesToBoardOrder() = runTest {
        val sleep = tracker("sleep")
        val walk = tracker("walk")
        checkIn(dec(14), walk, sleep)
        checkIn(dec(15), walk, sleep)
        val id = checkIn(dec(16), walk, sleep)
        assertEquals(MomentLine.Running("😴", "Sleep", 3), ok(journal.momentLine(id)))
    }

    /** Dec 14 2026 is a Monday: Sunday's check-in is last week's. */
    @Test fun theWeekStartsMonday() = runTest {
        checkIn(dec(13))
        checkIn(dec(14))
        val id = checkIn(dec(16))
        assertEquals(MomentLine.ThisWeek(EntryKind.CHECKIN, 2), ok(journal.momentLine(id)))
    }

    @Test fun entriesCountEntries() = runTest {
        checkIn(dec(14))
        checkIn(dec(15))
        val id = entry(dec(16))
        assertEquals(MomentLine.ThisWeek(EntryKind.ENTRY, 1), ok(journal.momentLine(id)))
    }

    /** Written on Dec 16 about Dec 4 (a Friday): its own week, and its own gap. */
    @Test fun aBackdatedEntryUsesItsOwnWeek() = runTest {
        entry(dec(1))
        entry(dec(3))
        entry(dec(14))
        clock.instant = at(dec(16))
        val id = ok(journal.saveEntry(null, EntryDraft("about the 4th", null, at(dec(4)))))
        assertEquals(MomentLine.ThisWeek(EntryKind.ENTRY, 3), ok(journal.momentLine(id)))
    }

    @Test fun aMissingEntryHasNoLine() = runTest {
        assertEquals(null, ok(journal.momentLine(99)))
    }
}
