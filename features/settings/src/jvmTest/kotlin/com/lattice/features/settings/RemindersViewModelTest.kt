package com.lattice.features.settings

import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.FixedAppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class RemindersViewModelTest {
    private val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"), TimeZone.UTC)
    private val settings = InMemoryReminderSettings()
    private val scope = CoroutineScope(SupervisorJob())
    private val vms = TestViewModels()

    @BeforeTest fun setUp() { Dispatchers.setMain(Dispatchers.Unconfined) }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        Dispatchers.resetMain()
    }

    private fun vm(granted: Boolean? = true) = vms.track(RemindersViewModel(settings, clock)).also {
        it.state.onEach { }.launchIn(scope)
        if (granted != null) it.refreshAccess(granted)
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
}
