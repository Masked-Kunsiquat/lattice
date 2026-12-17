package com.lattice.features.settings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import com.lattice.core.ui.text.UiText
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class SuggestionsContentTest {
    private class Recorder : SuggestionsActions {
        val calls = mutableListOf<Boolean>()
        var retries = 0
        var setupRetries = 0
        override fun setEnabled(enabled: Boolean) { calls += enabled }
        override fun retryLoad() { retries++ }
        override fun retrySetup() { setupRetries++ }
    }

    @Test fun switchAndStatusText() = runComposeUiTest {
        val actions = Recorder()
        setContent { LatticeTheme { SuggestionsContent(SuggestionsUiState(enabled = true, status = NanoStatus.Downloading(40), loaded = true), actions, {}) } }
        onNodeWithText("Suggest details from entries (Gemini Nano, on this phone)").assertExists()
        onNodeWithText("Downloading 40%").assertExists()
        onNodeWithTag("suggestions-switch").assertIsOn().performClick()
        assertEquals(listOf(false), actions.calls)
    }

    @Test fun aFailedSetupOffersTryAgain() = runComposeUiTest {
        val actions = Recorder()
        setContent { LatticeTheme { SuggestionsContent(SuggestionsUiState(enabled = true, status = NanoStatus.Failed(UiText.Raw("no space")), loaded = true), actions, {}) } }
        onNodeWithTag("nano-retry").performClick()
        assertEquals(1, actions.setupRetries)
    }

    @Test fun noRetryWhileReady() = runComposeUiTest {
        setContent { LatticeTheme { SuggestionsContent(SuggestionsUiState(enabled = true, status = NanoStatus.Ready, loaded = true), Recorder(), {}) } }
        onNodeWithTag("nano-retry").assertDoesNotExist()
    }

    @Test fun noStatusWhenOff() = runComposeUiTest {
        setContent { LatticeTheme { SuggestionsContent(SuggestionsUiState(loaded = true), Recorder(), {}) } }
        onNodeWithTag("nano-status").assertDoesNotExist()
    }

    @Test fun statusWordings() {
        assertEquals("Checking\u2026", NanoStatus.Checking.text.english())
        assertEquals("Ready", NanoStatus.Ready.text.english())
        assertEquals("Downloading 40%", NanoStatus.Downloading(40).text.english())
        assertEquals("Not available on this phone", NanoStatus.NotSupported.text.english())
        assertEquals("Couldn't set up suggestions: x", NanoStatus.Failed(UiText.Raw("x")).text.english())
    }

    @Test fun noSwitchUntilTheSettingIsRead() = runComposeUiTest {
        setContent { LatticeTheme { SuggestionsContent(SuggestionsUiState(), Recorder(), {}) } }
        onNodeWithTag("suggestions-loading").assertExists()
        onNodeWithTag("suggestions-switch").assertDoesNotExist()
    }

    @Test fun aReadFailureShowsRetryNotTheSwitch() = runComposeUiTest {
        val actions = Recorder()
        setContent { LatticeTheme { SuggestionsContent(SuggestionsUiState(loadError = true), actions, {}) } }
        onNodeWithText("Couldn't read the suggestions setting.").assertExists()
        onNodeWithTag("suggestions-switch").assertDoesNotExist()
        onNodeWithText("Retry").performClick()
        assertEquals(1, actions.retries)
    }
}
