package com.lattice.features.people.today

import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.reminders.DateItem
import com.lattice.core.data.reminders.TouchItem
import com.lattice.core.data.reminders.dateKey
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.people.TestViewModels
import com.lattice.features.people.english
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var people: PeopleRepository
    private lateinit var memory: PersonMemoryRepository
    private lateinit var vm: TodayViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val viewModels = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
        db = inMemoryLatticeDatabase()
        val journal = JournalRepository(db, clock, InMemoryPhotoStore())
        people = PeopleRepository(db, journal, clock)
        memory = PersonMemoryRepository(db, clock)
        vm = viewModels.track(TodayViewModel(ReminderRepository(db, clock), clock))
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        viewModels.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun person(name: String, handle: String): Long = (await { people.create(name, handle) } as DataResult.Success).data

    /** A birthday today, so it is current. Returns the date row id. */
    private fun birthdayToday(personId: Long): Long =
        (await { memory.addDate(personId, "Birthday", 12, 4, 1990, true, 0) } as DataResult.Success).data

    @Test fun snoozeMovesRowToSnoozedSection() {
        val key = dateKey(birthdayToday(person("Sam", "sam")))
        await { vm.state.first { it?.plan?.items?.map { i -> i.key } == listOf(key) } }
        vm.snooze(key, 7)
        val plan = await { vm.state.first { it != null && it.plan.items.isEmpty() } }!!.plan
        assertEquals(listOf(key), plan.snoozed.map { it.first.key })
        assertEquals(LocalDate(2026, 12, 11), plan.snoozed.single().second)
    }

    @Test fun unsnoozeRestores() {
        val key = dateKey(birthdayToday(person("Sam", "sam")))
        vm.snooze(key, 1)
        await { vm.state.first { it != null && it.plan.items.isEmpty() && it.plan.snoozed.size == 1 } }
        vm.unsnooze(key)
        val plan = await { vm.state.first { it != null && it.plan.snoozed.isEmpty() } }!!.plan
        assertEquals(listOf(key), plan.items.map { it.key })
    }

    @Test fun aFailedSnoozeSaysSoAndKeepsTheRow() {
        val key = dateKey(birthdayToday(person("Sam", "sam")))
        await { vm.state.first { it?.plan?.items?.map { i -> i.key } == listOf(key) } }
        // Insert and update both fail (an upsert may fall back from one to the other).
        await {
            db.useWriterConnection { c ->
                c.execSQL("CREATE TRIGGER fail_snooze_insert BEFORE INSERT ON snoozes BEGIN SELECT RAISE(ABORT, 'no'); END")
                c.execSQL("CREATE TRIGGER fail_snooze_update BEFORE UPDATE ON snoozes BEGIN SELECT RAISE(ABORT, 'no'); END")
            }
        }
        vm.snooze(key, 1)
        assertEquals("Could not snooze.", await { vm.message.first { it != null } }.english())
        val plan = vm.state.value!!.plan
        assertEquals(listOf(key), plan.items.map { it.key })
        assertEquals(emptyList(), plan.snoozed)
    }

    @Test fun resumingOnANewDayReplans() {
        val clock = MovableClock(Instant.parse("2026-12-04T12:00:00Z"))
        val sam = person("Sam", "sam")
        await { memory.addDate(sam, "Birthday", 12, 6, 1990, true, 7) }
        val moving = viewModels.track(TodayViewModel(ReminderRepository(db, clock), clock))
        moving.state.onEach { }.launchIn(scope)
        val first = await { moving.state.first { it != null && it.plan.items.isNotEmpty() } }!!.plan
        assertEquals(2, (first.items.single() as DateItem).daysUntil)
        // The repository flow does not tick at midnight: resuming on the next day re-plans.
        clock.now = Instant.parse("2026-12-05T08:00:00Z")
        moving.refreshDay()
        val next = await { moving.state.first { (it?.plan?.items?.singleOrNull() as? DateItem)?.daysUntil == 1 } }
        assertEquals(1, (next!!.plan.items.single() as DateItem).daysUntil)
    }

    @Test fun todayIsTheClocksDay() {
        assertEquals(LocalDate(2026, 12, 4), await { vm.state.first { it != null } }!!.today)
        val clock = MovableClock(Instant.parse("2026-12-04T12:00:00Z"))
        val moving = viewModels.track(TodayViewModel(ReminderRepository(db, clock), clock))
        moving.state.onEach { }.launchIn(scope)
        clock.now = Instant.parse("2026-12-05T08:00:00Z")
        moving.refreshDay()
        await { moving.state.first { it?.today == LocalDate(2026, 12, 5) } }
    }

    /** A re-plan the data triggers after midnight (no resume) carries its own day, so dates format against it. */
    @Test fun aReplanAfterMidnightCarriesItsOwnDay() {
        val clock = MovableClock(Instant.parse("2026-12-04T12:00:00Z"))
        val sam = person("Sam", "sam")
        val moving = viewModels.track(TodayViewModel(ReminderRepository(db, clock), clock))
        moving.state.onEach { }.launchIn(scope)
        await { moving.state.first { it?.today == LocalDate(2026, 12, 4) } }
        clock.now = Instant.parse("2026-12-05T08:00:00Z")
        await { memory.addDate(sam, "Birthday", 12, 6, 1990, true, 7) }
        val view = await { moving.state.first { it?.plan?.items?.isNotEmpty() == true } }!!
        assertEquals(LocalDate(2026, 12, 5), view.today)
        assertEquals(1, (view.plan.items.single() as DateItem).daysUntil)
    }

    @Test fun resumingInANewZoneReplansTheSameDay() {
        // Stay in touch turned on at 23:30 UTC on Nov 20: that is Nov 21 in Paris.
        val clock = MovableClock(Instant.parse("2026-11-20T23:30:00Z"))
        val repo = ReminderRepository(db, clock)
        val sam = person("Sam", "sam")
        await { repo.setStayInTouch(sam, 2) }
        clock.now = Instant.parse("2026-12-04T12:00:00Z")
        val moving = viewModels.track(TodayViewModel(repo, clock))
        moving.state.onEach { }.launchIn(scope)
        // In UTC it started Nov 20, so two weeks later it is due today (Dec 4).
        await { moving.state.first { it != null && it.plan.items.any { item -> item is TouchItem } } }
        // Same date in Paris, but it started Nov 21 there, so it is not due until tomorrow.
        clock.zone = TimeZone.of("Europe/Paris")
        moving.refreshDay()
        await { moving.state.first { it != null && it.plan.items.none { item -> item is TouchItem } } }
    }

    private class MovableClock(var now: Instant, var zone: TimeZone = TimeZone.UTC) : AppClock {
        override fun now(): Instant = now
        override fun timeZone(): TimeZone = zone
    }

    @Test fun deletedPersonDisappearsFromToday() {
        val sam = person("Sam", "sam")
        val alex = person("Alex", "alex")
        val samKey = dateKey(birthdayToday(sam))
        birthdayToday(alex)
        vm.snooze(samKey, 1)
        await { vm.state.first { it != null && it.plan.items.size == 1 && it.plan.snoozed.size == 1 } }
        await { people.delete(sam) }
        val plan = await { vm.state.first { it != null && it.plan.snoozed.isEmpty() } }!!.plan
        assertEquals(listOf(alex), plan.items.map { it.personId })
    }
}
