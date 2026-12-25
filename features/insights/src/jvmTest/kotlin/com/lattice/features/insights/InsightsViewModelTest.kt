package com.lattice.features.insights

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.insights.InsightsRepository
import com.lattice.core.data.insights.Metric
import com.lattice.core.data.insights.Span
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

class InsightsViewModelTest {
    private val mainThread = Executors.newSingleThreadExecutor()
    private val main = mainThread.asCoroutineDispatcher()
    private lateinit var db: LatticeDatabase
    private val now = Instant.parse("2026-12-17T12:00:00Z")
    private val today = LocalDate(2026, 12, 17)
    private val clock = MovableClock(now)
    private val vms = mutableListOf<InsightsViewModel>()

    @BeforeTest fun setUp() {
        // A real thread for Main, not an unconfined dispatcher: a cancelled computation resumes through
        // dispatch(), which both Unconfined and UnconfinedTestDispatcher refuse (an uncaught exception
        // that fails a later coroutine test in the same JVM).
        Dispatchers.setMain(main)
        db = inMemoryLatticeDatabase()
    }

    @AfterTest fun tearDown() {
        vms.forEach { it.viewModelScope.cancel() }
        db.close()
        Dispatchers.resetMain()
        mainThread.shutdown()
    }

    /** Runs a view-model action on Main, as the app does: the view model's state is Main's alone. */
    private fun <T> onMain(block: () -> T): T = runBlocking(main) { block() }

    private fun InsightsViewModel.refreshed() = apply { onMain { refresh() } }

    private fun vm(handle: SavedStateHandle = SavedStateHandle(), computeContext: CoroutineContext = Dispatchers.Default) =
        InsightsViewModel(handle, InsightsRepository(db), clock, computeContext).also { vms += it }

    /** A check-in [daysAgo] days before today, at noon UTC. */
    private fun checkIn(daysAgo: Int, valence: Double = 0.5) = runBlocking {
        val at = now - daysAgo.days
        val r = JournalRepository(db, FixedAppClock(at), InMemoryPhotoStore()).saveCheckIn(CheckInDraft(Mood(valence, null), emptyList(), emptyList(), ""))
        assertIs<DataResult.Success<*>>(r)
    }

    private fun InsightsViewModel.settled(): InsightsUiState =
        runBlocking { withTimeout(10_000) { state.first { it.view !is InsightsView.Loading } } }

    @Test fun anEmptyJournalIsEmpty() {
        val vm = vm().refreshed()
        assertEquals(InsightsView.Empty, vm.settled().view)
    }

    @Test fun aJournalIsReadyOnTheYearView() {
        checkIn(400)
        checkIn(3)
        val s = vm().refreshed().settled()
        assertEquals(Span.YEAR, s.span)
        assertEquals(Metric.MOOD, s.metric)
        assertEquals(2026, s.year)
        val ready = assertIs<InsightsView.Ready>(s.view)
        assertEquals(2025..2026, ready.years)
        assertEquals(today.minus(DatePeriod(days = 364)), ready.from)
        assertEquals(today, ready.to)
        assertTrue(ready.calendar.isNotEmpty())
    }

    @Test fun theNinetyDayViewHidesWeekdays() {
        checkIn(3)
        val handle = SavedStateHandle()
        val vm = vm(handle).refreshed()
        vm.settled()
        onMain { vm.setSpan(Span.D90) }
        val ready = runBlocking {
            withTimeout(10_000) { vm.state.first { (it.view as? InsightsView.Ready)?.rows?.weekdaysHidden == true } }
        }.view as InsightsView.Ready
        assertEquals(today.minus(DatePeriod(days = 89)), ready.from)
        assertEquals("D90", handle.get<String>("insights_span"))
    }

    /** Process death on the tab, or Back from search: the view comes back as it was. */
    @Test fun aRestoredViewKeepsItsChoices() {
        checkIn(400)
        checkIn(3)
        val handle = SavedStateHandle(mapOf("insights_span" to "D90", "insights_metric" to "ENERGY", "insights_year" to 2025))
        val s = vm(handle).refreshed().settled()
        assertEquals(Span.D90, s.span)
        assertEquals(Metric.ENERGY, s.metric)
        assertEquals(2025, s.year)
    }

    @Test fun anUnknownSavedChoiceFallsBack() {
        val handle = SavedStateHandle(mapOf("insights_span" to "WEEK", "insights_metric" to "SLEEP"))
        val s = vm(handle).state.value
        assertEquals(Span.YEAR, s.span)
        assertEquals(Metric.MOOD, s.metric)
    }

    /** The tab shown again the next day: the spans end on the new today. */
    @Test fun refreshReadsTheNewToday() {
        checkIn(3)
        val vm = vm().refreshed()
        assertEquals(today, (vm.settled().view as InsightsView.Ready).to)
        clock.instant = now + 1.days
        onMain { vm.refresh() }
        val next = LocalDate(2026, 12, 18)
        runBlocking { withTimeout(10_000) { vm.state.first { (it.view as? InsightsView.Ready)?.to == next } } }
    }

    /** Nobody picked a year: after New Year the calendar shows the new one, and nothing is saved. */
    @Test fun theCalendarFollowsTheNewYearUntilAYearIsPicked() {
        checkIn(3)
        val handle = SavedStateHandle()
        val vm = vm(handle).refreshed()
        assertEquals(2026, vm.settled().year)
        clock.instant = Instant.parse("2027-01-02T12:00:00Z")
        onMain { vm.refresh() }
        runBlocking { withTimeout(10_000) { vm.state.first { (it.view as? InsightsView.Ready)?.to == LocalDate(2027, 1, 2) } } }
        assertEquals(2027, vm.state.value.year)
        assertEquals(null, handle.get<Int>("insights_year"))
    }

    /** The trend's first week runs from today − 90: a mood that day still counts in it. */
    @Test fun theFirstWeekOfTheTrendIsWhole() {
        checkIn(90)
        checkIn(3)
        val vm = vm(SavedStateHandle(mapOf("insights_span" to "D90"))).refreshed()
        val ready = vm.settled().view as InsightsView.Ready
        assertEquals(today.minus(DatePeriod(days = 90)), ready.trend.first().start)
        assertEquals(0.5, ready.trend.first().mean)
    }

    /** A read that fails (here a table gone: the day facts cannot be read) shows Failed, not a spinner. */
    @Test fun aFailedReadShowsFailed() {
        checkIn(3)
        val vm = vm()
        runBlocking { db.useWriterConnection { it.execSQL("DROP TABLE tracker_events") } }
        onMain { vm.refresh() }
        assertEquals(InsightsView.Failed, vm.settled().view)
    }

    /** Energy with no mood (a restored entry) is still a journal: the Energy view reads it (#122). */
    @Test fun anEnergyOnlyJournalIsNotEmpty() {
        checkIn(3)
        runBlocking { db.useWriterConnection { it.execSQL("UPDATE entries SET valence = NULL, energy = 1.0") } }
        val vm = vm().refreshed()
        assertIs<InsightsView.Ready>(vm.settled().view)
    }

    /** A computation started from an older read never shows after a newer read failed (#122). */
    @Test fun aComputationFromBeforeAFailedReadNeverShows() {
        checkIn(3)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val vm = vm(computeContext = executor.asCoroutineDispatcher()).refreshed()
            assertIs<InsightsView.Ready>(vm.settled().view)
            val gate = CountDownLatch(1)
            executor.execute { gate.await() } // holds the next computation
            runBlocking { db.useWriterConnection { it.execSQL("DROP TABLE tracker_events") } }
            onMain {
                vm.refresh()
                vm.setSpan(Span.D90) // computes from the old read, behind the gate; queued after the read
            }
            runBlocking { withTimeout(10_000) { vm.state.first { it.view == InsightsView.Failed } } }
            gate.countDown()
            executor.submit {}.get() // the held computation has run
            runBlocking(main) {} // and anything it handed back to Main
            assertEquals(InsightsView.Failed, vm.state.value.view)
        } finally {
            executor.shutdown()
        }
    }

    @Test fun showYearStaysInRange() {
        checkIn(400)
        val vm = vm().refreshed()
        vm.settled()
        onMain { vm.showYear(2019) }
        assertEquals(2025, vm.state.value.year)
        onMain { vm.showYear(2031) }
        assertEquals(2026, vm.state.value.year)
    }
}
