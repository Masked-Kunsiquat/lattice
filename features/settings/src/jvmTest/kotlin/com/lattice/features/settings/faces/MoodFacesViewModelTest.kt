package com.lattice.features.settings.faces

import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.data.testing.InMemoryAppearanceSettings
import com.lattice.features.settings.TestViewModels
import com.lattice.features.settings.english
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class MoodFacesViewModelTest {
    private val settings = InMemoryAppearanceSettings()
    private val scope = CoroutineScope(SupervisorJob())
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        Dispatchers.resetMain()
    }

    private fun vm() = vms.track(MoodFacesViewModel(settings)).also { it.state.onEach { }.launchIn(scope) }

    @Test fun theStoredStyleIsSelected() {
        runBlocking { settings.setMoodFaces(MoodFaceStyle.ROUND) }
        assertEquals(MoodFaceStyle.ROUND, vm().state.value.selected)
    }

    @Test fun choosingSavesAtOnce() {
        val vm = vm()
        vm.choose(MoodFaceStyle.EMOJI)
        assertEquals(MoodFaceStyle.EMOJI, runBlocking { settings.moodFaces.first() })
        assertEquals(MoodFaceStyle.EMOJI, vm.state.value.selected)
        assertNull(vm.state.value.message)
    }

    @Test fun aFailedSaveKeepsTheOldStyleAndSaysSo() {
        val vm = vm()
        vm.choose(MoodFaceStyle.LINE)
        settings.failSaves = true
        vm.choose(MoodFaceStyle.EMOJI)
        assertEquals(MoodFaceStyle.LINE, vm.state.value.selected)
        assertEquals("Couldn't save that setting.", vm.state.value.message.english())
        vm.messageShown()
        assertNull(vm.state.value.message)
    }
}
