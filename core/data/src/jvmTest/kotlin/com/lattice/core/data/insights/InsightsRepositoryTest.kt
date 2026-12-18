package com.lattice.core.data.insights

import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.RepoFixture
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.repository.ok
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class InsightsRepositoryTest {
    private val f = RepoFixture()
    private val insights = InsightsRepository(f.db)

    @AfterTest fun tearDown() = f.close()

    private fun at(iso: String): Instant = Instant.parse(iso)
    private fun day(iso: String) = LocalDate.parse(iso)

    private suspend fun entry(text: String, iso: String, mood: Mood? = null): Long =
        ok(f.journal.saveEntry(null, EntryDraft(text, mood, at(iso))))

    private suspend fun checkIn(iso: String, mood: Mood = Mood(0.0, null), taps: List<TrackerTap> = emptyList(), with: List<Long> = emptyList()): Long =
        ok(
            JournalRepository(f.db, FixedAppClock(at(iso)), InMemoryPhotoStore())
                .saveCheckIn(CheckInDraft(mood, taps, with.map { WithPerson(it, null) }, "")),
        )

    private suspend fun load(from: String, to: String): InsightsData = ok(insights.load(day(from), day(to)))

    @Test fun dayMeansIgnoreMissingValues() = runBlocking {
        checkIn("2026-12-01T08:00:00Z", Mood(0.5, null))
        checkIn("2026-12-01T18:00:00Z", Mood(1.0, 1.0))
        val d = load("2026-12-01", "2026-12-01").days.single()
        assertEquals(0.75, d.mood!!, 1e-12)
        assertEquals(1.0, d.energy!!, 1e-12)
    }

    @Test fun trackerTotalsCountABareTapAsOne() = runBlocking {
        val sleep = f.trackerId("sleep")
        checkIn("2026-12-01T08:00:00Z", taps = listOf(TrackerTap(sleep, 6.5)))
        checkIn("2026-12-01T09:00:00Z", taps = listOf(TrackerTap(sleep, null)))
        checkIn("2026-12-02T09:00:00Z", taps = listOf(TrackerTap(sleep, null)))
        val days = load("2026-12-01", "2026-12-02").days
        assertEquals(TrackerDayFact(7.5, 6.5), days[0].trackers[sleep])
        assertEquals(TrackerDayFact(1.0, null), days[1].trackers[sleep])
    }

    @Test fun mentionIsNeverContact() = runBlocking {
        val sam = ok(f.people.create("Sam", "sam"))
        entry("Lunch with @sam", "2026-12-01T12:00:00Z", Mood(0.5, null))
        val mentioned = load("2026-12-01", "2026-12-01")
        assertTrue(mentioned.contactDays.isEmpty())
        assertNull(mentioned.firstContactDay)
        checkIn("2026-12-02T12:00:00Z", with = listOf(sam))
        val with = load("2026-12-01", "2026-12-02")
        assertEquals(mapOf(sam to setOf(day("2026-12-02"))), with.contactDays)
        assertEquals(day("2026-12-02"), with.firstContactDay)
    }

    @Test fun firstDaysSeeOutsideTheRange() = runBlocking {
        val sam = ok(f.people.create("Sam", "sam"))
        val coffee = f.trackerId("coffee")
        checkIn("2026-11-01T08:00:00Z", taps = listOf(TrackerTap(coffee, null)), with = listOf(sam))
        checkIn("2026-12-05T08:00:00Z", taps = listOf(TrackerTap(coffee, null)))
        val data = load("2026-12-01", "2026-12-31")
        assertEquals(day("2026-11-01"), data.firstTrackerDay[coffee])
        assertEquals(day("2026-11-01"), data.firstContactDay)
        assertTrue(data.contactDays.isEmpty())
        assertEquals(listOf(day("2026-12-05")), data.days.map { it.date })
    }

    @Test fun emptyJournal() = runBlocking {
        val data = load("2026-01-01", "2026-12-31")
        assertTrue(data.days.isEmpty())
        assertTrue(data.firstTrackerDay.isEmpty())
        assertTrue(data.contactDays.isEmpty())
        assertNull(data.firstContactDay)
        assertNull(ok(insights.firstInsightDay()))
    }

    /** A restored entry may carry energy and no mood (#122): its day still starts the journal for Insights. */
    @Test fun theFirstDayCountsEnergyWithoutAMood() = runBlocking {
        val id = entry("restored", "2026-03-02T12:00:00Z", Mood(0.5, 1.0))
        f.db.useWriterConnection { it.execSQL("UPDATE entries SET valence = NULL WHERE id = $id") }
        checkIn("2026-05-01T12:00:00Z")
        assertEquals(day("2026-03-02"), ok(insights.firstInsightDay()))
    }
}
