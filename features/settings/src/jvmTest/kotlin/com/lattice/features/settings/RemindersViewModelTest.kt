package com.lattice.features.settings

import com.lattice.core.data.settings.ReminderScheduleException
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.FixedAppClock
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class RemindersViewModelTest {
    private val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"), TimeZone.UTC)
    private val settings = InMemoryReminderSettings()
    private val scope = CoroutineScope(SupervisorJob())
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        Dispatchers.resetMain()
    }

    private fun vm(granted: Boolean? = true) = vms.track(RemindersViewModel(settings, clock)).also {
        it.state.onEach { }.launchIn(scope)
        if (granted != null) it.refreshAccess(granted)
    }

    @Test fun theStateCarriesToday() {
        assertEquals(LocalDate(2026, 12, 4), vm().state.value.today)
    }

    @Test fun pauseOneWeekSetsTodayPlus7() {
        val vm = vm()
        vm.pauseDays(7)
        assertEquals(LocalDate(2026, 12, 11), vm.state.value.pausedUntil)
    }

    @Test fun pauseOneDaySetsTomorrow() {
        val vm = vm()
        vm.pauseDays(1)
        assertEquals(LocalDate(2026, 12, 5), vm.state.value.pausedUntil)
    }

    @Test fun resumeClearsPause() {
        val vm = vm()
        vm.pauseDays(7)
        vm.resume()
        assertNull(vm.state.value.pausedUntil)
    }

    @Test fun enablingDigestRequestsPermissionWhenMissing() {
        val vm = vm(granted = false)
        vm.setDigestEnabled(true)
        assertTrue(vm.state.value.requestPermission)
        assertTrue(vm.state.value.digestEnabled)
        vm.requestHandled()
        vm.onAccessResult(true)
        assertFalse(vm.state.value.requestPermission)
        assertFalse(vm.state.value.notificationsOff)
    }

    @Test fun thePermissionRequestIsOneShot() {
        val vm = vm(granted = false)
        vm.setDigestEnabled(true)
        assertTrue(vm.state.value.requestPermission)
        vm.requestHandled()
        assertFalse(vm.state.value.requestPermission, "seen once, it does not ask again by itself")
        vm.setDigestEnabled(false)
        assertFalse(vm.state.value.requestPermission, "turning a reminder off never asks")
        vm.setCheckInEnabled(true)
        assertTrue(vm.state.value.requestPermission, "the next enable while still not granted asks again")
    }

    @Test fun enablingWhenGrantedDoesNotRequest() {
        val vm = vm(granted = true)
        vm.setCheckInEnabled(true)
        assertFalse(vm.state.value.requestPermission)
        assertTrue(vm.state.value.checkInEnabled)
    }

    @Test fun deniedPermissionShowsOpenSettingsRow() {
        val vm = vm(granted = false)
        assertFalse(vm.state.value.notificationsOff)
        vm.setDigestEnabled(true)
        vm.requestHandled()
        vm.onAccessResult(false)
        assertTrue(vm.state.value.digestEnabled, "the setting stays on")
        assertTrue(vm.state.value.notificationsOff)
        vm.refreshAccess(true)
        assertFalse(vm.state.value.notificationsOff)
    }

    @Test fun minutesAreClamped() {
        val vm = vm()
        vm.setDigestMinute(5000)
        vm.setCheckInMinute(-3)
        assertEquals(1439, vm.state.value.digestMinute)
        assertEquals(0, vm.state.value.checkInMinute)
    }

    @Test fun expiredPauseIsNotShown() {
        val vm = vm()
        vm.pauseDays(1)
        val later = RemindersViewModel(settings, FixedAppClock(Instant.parse("2026-12-05T12:00:00Z"), TimeZone.UTC))
        vms.track(later)
        later.state.onEach { }.launchIn(scope)
        assertNull(later.state.value.pausedUntil)
    }

    @Test fun aReadFailureShowsAnErrorAndRetryReadsAgain() {
        val flaky = FlakySettings(settings).apply { failReads = true }
        val vm = vms.track(RemindersViewModel(flaky, clock)).also { it.state.onEach { }.launchIn(scope) }
        assertTrue(vm.state.value.loadError)
        assertFalse(vm.state.value.loaded)
        flaky.failReads = false
        vm.retryLoad()
        assertFalse(vm.state.value.loadError)
        assertTrue(vm.state.value.loaded)
    }

    @Test fun aFailedWriteShowsAMessage() {
        val flaky = FlakySettings(settings).apply { writeFailure = IllegalStateException("disk full") }
        val vm = vms.track(RemindersViewModel(flaky, clock)).also { it.state.onEach { }.launchIn(scope) }
        vm.setDigestMinute(600)
        assertEquals("Couldn't save that setting.", vm.state.value.message.english())
        assertEquals(1140, vm.state.value.digestMinute)
        vm.messageShown()
        assertNull(vm.state.value.message)
    }

    @Test fun aSavedValueThatCouldNotBeScheduledSaysSo() {
        val flaky = FlakySettings(settings).apply { scheduleFails = true }
        val vm = vms.track(RemindersViewModel(flaky, clock)).also { it.state.onEach { }.launchIn(scope) }
        vm.setDigestMinute(600)
        assertEquals("Saved, but the reminder couldn't be scheduled.", vm.state.value.message.english())
        assertEquals(600, vm.state.value.digestMinute)
    }

    @Test fun aPauseThatEndedOvernightStopsShowingOnResume() {
        val moving = MovingClock(Instant.parse("2026-12-04T12:00:00Z"))
        val vm = vms.track(RemindersViewModel(settings, moving)).also { it.state.onEach { }.launchIn(scope) }
        vm.refreshAccess(true)
        vm.pauseDays(1)
        assertEquals(LocalDate(2026, 12, 5), vm.state.value.pausedUntil)
        moving.now = Instant.parse("2026-12-05T08:00:00Z")
        vm.refreshAccess(true) // the screen resumes; access did not change
        assertNull(vm.state.value.pausedUntil)
    }

    /** CodeRabbit on #179: with the page left open across midnight, a pause that ends gives way to the chips with no resume. */
    @Test fun aPauseThatEndsWhileThePageIsOpenStopsShowing() {
        val moving = MovingClock(Instant.parse("2026-12-04T12:00:00Z"))
        val vm = vms.track(RemindersViewModel(settings, moving)).also { it.state.onEach { }.launchIn(scope) }
        vm.refreshAccess(true)
        vm.pauseDays(1)
        assertEquals(LocalDate(2026, 12, 5), vm.state.value.pausedUntil)
        // 100 ms before midnight, so the day loop's next look comes 100 ms later.
        moving.now = Instant.parse("2026-12-04T23:59:59.900Z")
        vm.refreshAccess(true)
        moving.now = Instant.parse("2026-12-05T00:00:01Z")
        runBlocking { withTimeout(5_000) { vm.state.first { it.pausedUntil == null } } }
        assertEquals(LocalDate(2026, 12, 5), vm.state.value.today)
    }
}

private class MovingClock(var now: Instant) : AppClock {
    override fun now(): Instant = now
    override fun timeZone(): TimeZone = TimeZone.UTC
}

/** Delegates to [inner]; reads, writes or the reschedule after a write can be made to fail. */
private class FlakySettings(private val inner: InMemoryReminderSettings) : ReminderSettings {
    var failReads = false
    var writeFailure: Exception? = null
    var scheduleFails = false

    private fun <T> read(source: Flow<T>): Flow<T> = flow {
        if (failReads) throw IllegalStateException("unreadable")
        emitAll(source)
    }

    private suspend fun write(block: suspend () -> Unit) {
        writeFailure?.let { throw it }
        block()
        if (scheduleFails) throw ReminderScheduleException(IllegalStateException("enqueue failed"))
    }

    override val digestEnabled = read(inner.digestEnabled)
    override val digestMinute = read(inner.digestMinute)
    override val pausedUntil = read(inner.pausedUntil)
    override val checkInEnabled = read(inner.checkInEnabled)
    override val checkInMinute = read(inner.checkInMinute)
    override val checkInOffered = read(inner.checkInOffered)

    override suspend fun setDigestEnabled(enabled: Boolean) = write { inner.setDigestEnabled(enabled) }
    override suspend fun setDigestMinute(minute: Int) = write { inner.setDigestMinute(minute) }
    override suspend fun pauseDigest(until: LocalDate?) = write { inner.pauseDigest(until) }
    override suspend fun setCheckInEnabled(enabled: Boolean) = write { inner.setCheckInEnabled(enabled) }
    override suspend fun setCheckInMinute(minute: Int) = write { inner.setCheckInMinute(minute) }
    override suspend fun markCheckInOffered() = write { inner.markCheckInOffered() }
}
