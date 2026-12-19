package com.lattice.features.journal.timeline

import com.lattice.features.journal.TestViewModels
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.FixedAppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class TimelineViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var vm: TimelineViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, FixedAppClock(Instant.parse("2026-12-04T12:00:00Z")), InMemoryPhotoStore())
        vm = vms.track(TimelineViewModel(journal, FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))))
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        // Stops every ViewModel the test made, so none outlives it and leaks into a later test.
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun add(at: String, mood: Mood?, text: String = "x") {
        await { journal.saveEntry(null, EntryDraft(text, mood, Instant.parse(at))) }
    }

    @Test fun groupsByLocalDateNewestFirst() {
        add("2026-12-03T08:00:00Z", Mood(0.0, null))
        add("2026-12-04T09:00:00Z", Mood(1.0, null))
        add("2026-12-03T20:00:00Z", Mood(0.5, null))
        val s = await { vm.state.first { it.days.sumOf { d -> d.items.size } == 3 } }
        assertEquals(listOf(LocalDate(2026, 12, 4), LocalDate(2026, 12, 3)), s.days.map { it.date })
        assertEquals(0.25, s.days[1].averageValence)
        assertEquals(Face.MEH, Face.nearest(s.days[1].averageValence!!))
        assertEquals(listOf(20, 8), s.days[1].items.map { it.occurredAt.toString().substring(11, 13).toInt() })
    }

    @Test fun dayWithoutMoodHasNoAverage() {
        add("2026-12-04T09:00:00Z", null, "just words")
        val s = await { vm.state.first { it.days.isNotEmpty() } }
        assertNull(s.days.single().averageValence)
    }

    /** The week strip's marks (#129): a day's mean face, a dot for a day with entries but no mood. */
    @Test fun marksAreTheDaysMeanFaceOrADot() {
        add("2026-12-04T09:00:00Z", Mood(1.0, null))
        add("2026-12-04T10:00:00Z", Mood(0.0, null))
        add("2026-12-03T09:00:00Z", null, "just words")
        val s = await { vm.state.first { it.days.sumOf { d -> d.items.size } == 3 } }
        assertEquals(DayMark.Mood(Face.GOOD, listOf(Face.GREAT, Face.MEH)), s.marks[LocalDate(2026, 12, 4)])
        assertEquals(DayMark.Plain, s.marks[LocalDate(2026, 12, 3)])
        assertNull(s.marks[LocalDate(2026, 12, 2)])
        assertEquals(LocalDate(2026, 12, 3), s.firstDay)
    }

    /** One slice per mood, oldest first; the mean 0.75 is a tie, which the day's last mood (great) decides. */
    @Test fun marksCarryEachMoodInLoggedOrder() {
        add("2026-12-04T20:00:00Z", Mood(1.0, null))
        add("2026-12-04T09:00:00Z", Mood(0.5, null))
        val s = await { vm.state.first { it.days.sumOf { d -> d.items.size } == 2 } }
        assertEquals(DayMark.Mood(Face.GREAT, listOf(Face.GOOD, Face.GREAT)), s.marks[LocalDate(2026, 12, 4)])
    }

    /** The newest entry has no mood: the last mood is the newest that has one (great), so the 0.75 tie is great. */
    @Test fun aNewestEntryWithoutAMoodIsSkipped() {
        add("2026-12-04T09:00:00Z", Mood(0.5, null))
        add("2026-12-04T12:00:00Z", Mood(1.0, null))
        add("2026-12-04T20:00:00Z", null, "just words")
        val s = await { vm.state.first { it.days.sumOf { d -> d.items.size } == 3 } }
        assertEquals(DayMark.Mood(Face.GREAT, listOf(Face.GOOD, Face.GREAT)), s.marks[LocalDate(2026, 12, 4)])
    }

    @Test fun aDayWithoutMoodsIsStillADot() {
        add("2026-12-03T09:00:00Z", null, "just words")
        add("2026-12-03T10:00:00Z", null, "more words")
        val s = await { vm.state.first { it.days.sumOf { d -> d.items.size } == 2 } }
        assertEquals(DayMark.Plain, s.marks[LocalDate(2026, 12, 3)])
    }

    private class MovingClock(var at: Instant) : AppClock {
        override fun now() = at
        override fun timeZone() = TimeZone.UTC
    }

    private fun dayVm(clock: AppClock): TimelineViewModel =
        vms.track(TimelineViewModel(journal, clock)).also { it.today.onEach { }.launchIn(scope) }

    /** Back on the timeline after midnight, the strip and "Today" move to the new day. */
    @Test fun theDayIsReadAgainOnResume() {
        val clock = MovingClock(Instant.parse("2026-12-03T10:00:00Z"))
        val v = dayVm(clock)
        assertEquals(LocalDate(2026, 12, 3), v.today.value)
        clock.at = Instant.parse("2026-12-04T08:00:00Z")
        v.refreshDay()
        assertEquals(LocalDate(2026, 12, 4), await { v.today.first { it == LocalDate(2026, 12, 4) } })
    }

    /** Left open across midnight, the timeline turns to the new day by itself. */
    @Test fun theDayTurnsAtMidnight() {
        val clock = MovingClock(Instant.parse("2026-12-03T23:59:59.900Z"))
        val v = dayVm(clock)
        assertEquals(LocalDate(2026, 12, 3), v.today.value)
        clock.at = Instant.parse("2026-12-04T00:00:01Z")
        assertEquals(LocalDate(2026, 12, 4), await { v.today.first { it == LocalDate(2026, 12, 4) } })
    }

    /** The day is looked at again at least every minute, so a clock or zone jump shows while the screen stays open. */
    @Test fun theDayIsCheckedAtLeastEveryMinute() {
        assertEquals(1.minutes, untilDayCheck(Instant.parse("2026-12-03T10:00:00Z"), TimeZone.UTC))
        assertEquals(100.milliseconds, untilDayCheck(Instant.parse("2026-12-03T23:59:59.900Z"), TimeZone.UTC))
        // A moment before midnight still waits at least 50 ms, so the loop can't spin.
        assertEquals(50.milliseconds, untilDayCheck(Instant.parse("2026-12-03T23:59:59.999Z"), TimeZone.UTC))
    }
}
