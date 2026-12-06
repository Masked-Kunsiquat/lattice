package com.lattice.features.settings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private class RecordingReminders : RemindersActions {
    val calls = mutableListOf<String>()
    override fun setDigestEnabled(enabled: Boolean) { calls += "digest=$enabled" }
    override fun setDigestMinute(minute: Int) { calls += "digestAt=$minute" }
    override fun pauseDays(days: Int) { calls += "pause=$days" }
    override fun resume() { calls += "resume" }
    override fun setCheckInEnabled(enabled: Boolean) { calls += "checkin=$enabled" }
    override fun setCheckInMinute(minute: Int) { calls += "checkinAt=$minute" }
    override fun retryLoad() { calls += "retry" }
}

@OptIn(ExperimentalTestApi::class)
class RemindersContentTest {
    @Test fun showsTimesPauseAndButtons() = runComposeUiTest {
        val actions = RecordingReminders()
        setContent {
            LatticeTheme { RemindersContent(RemindersUiState(digestEnabled = true, pausedUntil = LocalDate(2026, 12, 11), loaded = true), actions, {}) }
        }
        onNodeWithText("7:00 PM").assertExists()
        onNodeWithText("9:00 PM").assertExists()
        onNodeWithText("Paused until Dec 11, 2026").assertExists()
        onNodeWithText("Notifications are off for Lattice").assertDoesNotExist()
        onNodeWithText("1 week").performClick()
        onNodeWithText("1 day").performClick()
        onNodeWithText("Resume").performClick()
        onNodeWithTag("digest-switch").assertIsOn()
        onNodeWithTag("checkin-switch").assertIsOff().performClick()
        assertEquals(listOf("pause=7", "pause=1", "resume", "checkin=true"), actions.calls)
    }

    @Test fun offRowOpensSettings() = runComposeUiTest {
        val actions = RecordingReminders()
        setContent { LatticeTheme { RemindersContent(RemindersUiState(digestEnabled = true, notificationsOff = true, loaded = true), actions, {}, onOpenSettings = { actions.calls += "open" }) } }
        onNodeWithText("Notifications are off for Lattice").assertExists()
        onNodeWithText("Open settings").performClick()
        assertEquals(listOf("open"), actions.calls)
    }

    @Test fun theTwoTimeRowsHaveDistinctNames() = runComposeUiTest {
        setContent { LatticeTheme { RemindersContent(RemindersUiState(digestEnabled = true, checkInEnabled = true, loaded = true), RecordingReminders(), {}) } }
        onNodeWithContentDescription("Digest time, 7:00 PM").assertExists()
        onNodeWithContentDescription("Check-in reminder time, 9:00 PM").assertExists()
        onNodeWithTag("checkin-time").performClick()
        onNodeWithText("Check-in reminder time").assertExists() // the picker's title
    }

    @Test fun pickingATimeStoresMinuteOfDay() = runComposeUiTest {
        val actions = RecordingReminders()
        setContent { LatticeTheme { RemindersContent(RemindersUiState(loaded = true), actions, {}) } }
        onNodeWithTag("digest-time").performClick()
        onNodeWithText("OK").performClick()
        assertEquals(listOf("digestAt=1140"), actions.calls)
    }

    @Test fun aReadFailureShowsRetryNotTheControls() = runComposeUiTest {
        val actions = RecordingReminders()
        setContent { LatticeTheme { RemindersContent(RemindersUiState(loadError = true), actions, {}) } }
        onNodeWithText("Couldn't read reminder settings.").assertExists()
        onNodeWithTag("digest-switch").assertDoesNotExist()
        onNodeWithText("Retry").performClick()
        assertEquals(listOf("retry"), actions.calls)
    }

    @Test fun noControlsUntilTheSettingsAreRead() = runComposeUiTest {
        val actions = RecordingReminders()
        setContent { LatticeTheme { RemindersContent(RemindersUiState(), actions, {}) } }
        onNodeWithTag("reminders-loading").assertExists()
        onNodeWithTag("digest-time").assertDoesNotExist()
        onNodeWithTag("digest-switch").assertDoesNotExist()
    }
}
