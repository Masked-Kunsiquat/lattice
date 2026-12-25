package com.lattice.features.settings

import com.lattice.core.ai.NanoInitResult
import com.lattice.core.ai.NanoInitializer
import com.lattice.core.ai.NanoSetupProblem
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.core.data.testing.InMemorySuggestionSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

private class ScriptedNano : NanoInitializer {
    var calls = 0
    val results = MutableSharedFlow<NanoInitResult>(extraBufferCapacity = 16)
    override fun initNanoFlow(): Flow<NanoInitResult> {
        calls++
        return results
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SuggestionsViewModelTest {
    private val settings = InMemorySuggestionSettings()
    private val nano = ScriptedNano()
    private val scope = CoroutineScope(SupervisorJob())
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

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
        assertEquals("Downloading 40%", vm.state.value.status?.text.english())
        nano.results.tryEmit(NanoInitResult.Success(1000))
        assertEquals("Ready", vm.state.value.status?.text.english())
    }

    @Test fun notSupportedShown() {
        val vm = vm()
        vm.setEnabled(true)
        nano.results.tryEmit(NanoInitResult.NotSupported)
        assertEquals("Not available on this phone", vm.state.value.status?.text.english())
    }

    @Test fun failedShowsReason() {
        val vm = vm()
        vm.setEnabled(true)
        nano.results.tryEmit(NanoInitResult.Failed(NanoSetupProblem.DOWNLOAD_FAILED))
        assertEquals("Couldn't set up suggestions: the model download failed. Try again later", vm.state.value.status?.text.english())
    }

    @Test fun setupFailureReadsItsSentence() {
        val vm = vm()
        vm.setEnabled(true)
        nano.results.tryEmit(NanoInitResult.Failed(NanoSetupProblem.NOT_AVAILABLE))
        assertEquals("Couldn't set up suggestions: on-device AI isn't available on this phone", vm.state.value.status?.text.english())
    }

    @Test fun tryAgainAfterAFailedSetupRunsItAgain() {
        val vm = vm()
        vm.setEnabled(true)
        vm.retrySetup() // still checking: nothing to retry
        assertEquals(1, nano.calls)
        nano.results.tryEmit(NanoInitResult.Failed(NanoSetupProblem.UNREACHABLE))
        vm.retrySetup()
        assertEquals(2, nano.calls)
        assertEquals(NanoStatus.Checking, vm.state.value.status)
        nano.results.tryEmit(NanoInitResult.Success(1000))
        assertEquals("Ready", vm.state.value.status?.text.english())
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

    @Test fun aReadFailureShowsAnErrorAndRetryReadsAgain() {
        kotlinx.coroutines.runBlocking { settings.setEnabled(true) }
        val flaky = FlakySuggestionSettings(settings).apply { failReads = true }
        val vm = vms.track(SuggestionsViewModel(flaky, nano)).also { it.state.onEach { }.launchIn(scope) }
        assertTrue(vm.state.value.loadError)
        assertFalse(vm.state.value.loaded)
        assertEquals(0, nano.calls)
        flaky.failReads = false
        vm.retryLoad()
        assertFalse(vm.state.value.loadError)
        assertTrue(vm.state.value.loaded)
        assertTrue(vm.state.value.enabled)
        assertEquals(1, nano.calls) // on: the retry checks Nano too
    }

    @Test fun aFailedRecheckReadOffersRetryEvenWhenTheStateReadWorked() {
        kotlinx.coroutines.runBlocking { settings.setEnabled(true) }
        // Read 1 is the state's own subscription (it works); read 2 is the opening recheck (it fails).
        val flaky = FlakySuggestionSettings(settings).apply { failRead = 2 }
        val vm = vms.track(SuggestionsViewModel(flaky, nano)).also { it.state.onEach { }.launchIn(scope) }
        assertTrue(vm.state.value.loadError)
        assertEquals(0, nano.calls)
        vm.retryLoad()
        assertFalse(vm.state.value.loadError)
        assertTrue(vm.state.value.enabled)
        assertEquals(1, nano.calls)
    }

    @Test fun aFailedWriteShowsAMessageAndStartsNothing() {
        val flaky = FlakySuggestionSettings(settings).apply { writeFailure = IllegalStateException("disk full") }
        val vm = vms.track(SuggestionsViewModel(flaky, nano)).also { it.state.onEach { }.launchIn(scope) }
        vm.setEnabled(true)
        assertEquals("Couldn't save that setting.", vm.state.value.message.english())
        assertFalse(vm.state.value.enabled)
        assertEquals(0, nano.calls)
        vm.messageShown()
        assertNull(vm.state.value.message.english())
    }
}

/** Delegates to [inner]; reads or writes can be made to fail. */
private class FlakySuggestionSettings(private val inner: SuggestionSettings) : SuggestionSettings {
    var failReads = false
    var writeFailure: Exception? = null

    /** Fails only the read with this number (1-based), counting every subscription. */
    var failRead: Int? = null
    private var reads = 0

    override val enabled: Flow<Boolean> = flow {
        reads++
        if (failReads || reads == failRead) throw IllegalStateException("unreadable")
        emitAll(inner.enabled)
    }

    override suspend fun setEnabled(enabled: Boolean) {
        writeFailure?.let { throw it }
        inner.setEnabled(enabled)
    }
}
