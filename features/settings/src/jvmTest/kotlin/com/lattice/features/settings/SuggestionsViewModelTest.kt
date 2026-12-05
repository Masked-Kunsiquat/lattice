package com.lattice.features.settings

import com.lattice.core.ai.NanoInitResult
import com.lattice.core.ai.NanoInitializer
import com.lattice.core.data.testing.InMemorySuggestionSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class ScriptedNano : NanoInitializer {
    var calls = 0
    val results = MutableSharedFlow<NanoInitResult>(extraBufferCapacity = 16)
    override fun initNanoFlow(): Flow<NanoInitResult> { calls++; return results }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SuggestionsViewModelTest {
    private val settings = InMemorySuggestionSettings()
    private val nano = ScriptedNano()
    private val scope = CoroutineScope(SupervisorJob())
    private val vms = TestViewModels()

    @BeforeTest fun setUp() { Dispatchers.setMain(Dispatchers.Unconfined) }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        Dispatchers.resetMain()
    }

    private fun vm() = vms.track(SuggestionsViewModel(settings, nano)).also { it.state.onEach { }.launchIn(scope) }

    @Test fun enablingSuggestionsRunsInitAndShowsDownloadingThenReady() {
        val vm = vm()
        vm.setEnabled(true)
        assertTrue(vm.state.value.enabled)
        assertEquals(1, nano.calls)
        assertEquals(NanoStatus.Checking, vm.state.value.status)
        nano.results.tryEmit(NanoInitResult.Downloading(40))
        assertEquals("Downloading 40%", vm.state.value.status?.text)
        nano.results.tryEmit(NanoInitResult.Success(1000))
        assertEquals("Ready", vm.state.value.status?.text)
    }

    @Test fun notSupportedShown() {
        val vm = vm()
        vm.setEnabled(true)
        nano.results.tryEmit(NanoInitResult.NotSupported)
        assertEquals("Not available on this phone", vm.state.value.status?.text)
    }

    @Test fun failedShowsReason() {
        val vm = vm()
        vm.setEnabled(true)
        nano.results.tryEmit(NanoInitResult.Failed("no space"))
        assertEquals("Couldn't set up suggestions: no space", vm.state.value.status?.text)
    }

    @Test fun disablingStartsNoInit() {
        val vm = vm()
        vm.setEnabled(false)
        assertEquals(0, nano.calls)
        assertFalse(vm.state.value.enabled)
        assertNull(vm.state.value.status)
    }

    @Test fun disablingAfterEnablingStopsAndClears() {
        val vm = vm()
        vm.setEnabled(true)
        vm.setEnabled(false)
        nano.results.tryEmit(NanoInitResult.Success(1))
        assertFalse(vm.state.value.enabled)
        assertNull(vm.state.value.status)
        assertEquals(1, nano.calls)
    }

    @Test fun openingWhileEnabledRechecks() {
        kotlinx.coroutines.runBlocking { settings.setEnabled(true) }
        val vm = vm()
        assertEquals(1, nano.calls)
        assertEquals(NanoStatus.Checking, vm.state.value.status)
    }
}
