package com.lattice.features.settings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class SuggestionsContentTest {
    private class Recorder : SuggestionsActions {
        val calls = mutableListOf<Boolean>()
        override fun setEnabled(enabled: Boolean) { calls += enabled }
    }

    @Test fun switchAndStatusText() = runComposeUiTest {
        val actions = Recorder()
        setContent { LatticeTheme { SuggestionsContent(SuggestionsUiState(enabled = true, status = NanoStatus.Downloading(40)), actions, {}) } }
        onNodeWithText("Suggest details from entries (Gemini Nano, on this phone)").assertExists()
        onNodeWithText("Downloading 40%").assertExists()
        onNodeWithTag("suggestions-switch").assertIsOn().performClick()
        assertEquals(listOf(false), actions.calls)
    }

    @Test fun noStatusWhenOff() = runComposeUiTest {
        setContent { LatticeTheme { SuggestionsContent(SuggestionsUiState(), Recorder(), {}) } }
        onNodeWithTag("nano-status").assertDoesNotExist()
    }

    @Test fun statusWordings() {
        assertEquals("Checking\u2026", NanoStatus.Checking.text)
        assertEquals("Ready", NanoStatus.Ready.text)
        assertEquals("Couldn't set up suggestions: x", NanoStatus.Failed("x").text)
    }
}
