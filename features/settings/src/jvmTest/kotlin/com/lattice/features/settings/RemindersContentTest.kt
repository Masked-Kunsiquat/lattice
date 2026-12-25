package com.lattice.features.settings

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

private class RecordingReminders : RemindersActions {
    val calls = mutableListOf<String>()
    override fun setDigestEnabled(enabled: Boolean) {
        calls += "digest=$enabled"
    }
    override fun setDigestMinute(minute: Int) {
        calls += "digestAt=$minute"
    }
    override fun pauseDays(days: Int) {
        calls += "pause=$days"
    }
    override fun resume() {
        calls += "resume"
    }
    override fun setCheckInEnabled(enabled: Boolean) {
        calls += "checkin=$enabled"
    }
    override fun setCheckInMinute(minute: Int) {
        calls += "checkinAt=$minute"
    }
    override fun retryLoad() {
        calls += "retry"
    }
}

@OptIn(ExperimentalTestApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RemindersContentTest {
    @Test fun showsTimesPauseAndButtons() = runComposeUiTest {
        val actions = RecordingReminders()
        setContent {
            LatticeTheme { RemindersContent(RemindersUiState(digestEnabled = true, checkInEnabled = true, loaded = true), actions, {}) }
        }
        onNodeWithText("7:00 PM").assertExists()
        onNodeWithText("9:00 PM").assertExists()
        onNodeWithText("Notifications are off for Lattice").assertDoesNotExist()
        onNodeWithText("1 week").performClick()
        onNodeWithText("1 day").performClick()
        onNodeWithTag("digest-switch").assertIsOn()
        onNodeWithTag("checkin-switch").assertIsOn().performClick()
        assertEquals(listOf("pause=7", "pause=1", "checkin=false"), actions.calls)
    }

    @Test fun theTimeHidesWhileOff() = runComposeUiTest {
        setContent { LatticeTheme { RemindersContent(RemindersUiState(loaded = true), RecordingReminders(), {}) } }
        onNodeWithTag("digest-switch").assertIsOff()
        onNodeWithTag("checkin-switch").assertIsOff()
        onNodeWithTag("digest-time").assertDoesNotExist()
        onNodeWithTag("checkin-time").assertDoesNotExist()
        onNodeWithText("1 day").assertDoesNotExist()
        onNodeWithText("Once a day: the dates and people to stay in touch with that are due.").assertExists()
        onNodeWithText("A nudge if you haven't checked in by then.").assertExists()
    }

    @Test fun pauseChipsOrPausedUntil() = runComposeUiTest {
        val actions = RecordingReminders()
        var paused by mutableStateOf<LocalDate?>(null)
        setContent {
            LatticeTheme {
                RemindersContent(RemindersUiState(digestEnabled = true, pausedUntil = paused, loaded = true, today = LocalDate(2026, 12, 24)), actions, {})
            }
        }
        onNodeWithText("Pause").assertExists()
        onNodeWithText("1 day").assertExists()
        onNodeWithText("1 week").assertExists()
        onNodeWithText("Resume").assertDoesNotExist()
        onNodeWithTag("paused-until").assertDoesNotExist()
        paused = LocalDate(2026, 12, 29)
        onNodeWithTag("paused-until").assertTextEquals("Paused until Dec 29")
        onNodeWithText("1 day").assertDoesNotExist()
        onNodeWithText("1 week").assertDoesNotExist()
        onNodeWithText("Resume").performClick()
        assertEquals(listOf("resume"), actions.calls)
        // Another year's date carries its year.
        paused = LocalDate(2027, 1, 4)
        onNodeWithTag("paused-until").assertTextEquals("Paused until Jan 4, 2027")
    }

    /** A pause set before the digest was turned off is still stored: turning it back on shows it, not the chips. */
    @Test fun aStoredPauseShowsWhenTheDigestIsOn() = runComposeUiTest {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val settings = InMemoryReminderSettings()
        val vms = TestViewModels()
        val scope = CoroutineScope(SupervisorJob())
        try {
            runBlocking { settings.pauseDigest(LocalDate(2026, 12, 29)) }
            val vm = vms.track(RemindersViewModel(settings, FixedAppClock(Instant.parse("2026-12-24T12:00:00Z"), TimeZone.UTC)))
            vm.refreshAccess(true)
            setContent {
                val state by vm.state.collectAsState()
                LatticeTheme { RemindersContent(state, vm, {}) }
            }
            onNodeWithTag("digest-switch").assertIsOff()
            onNodeWithTag("paused-until").assertDoesNotExist()
            onNodeWithTag("digest-switch").performClick()
            onNodeWithTag("digest-switch").assertIsOn()
            onNodeWithTag("paused-until").assertTextEquals("Paused until Dec 29")
            onNodeWithText("Resume").assertExists()
            onNodeWithText("1 day").assertDoesNotExist()
        } finally {
            vms.clear(scope)
            Dispatchers.resetMain()
        }
    }

    @Test fun theNotificationsBannerIsAStatusLine() = runComposeUiTest {
        setContent {
            LatticeTheme { RemindersContent(RemindersUiState(digestEnabled = true, notificationsOff = true, loaded = true), RecordingReminders(), {}) }
        }
        onNode(hasTestTag("status-icon-attention") and hasAnyAncestor(hasTestTag("notifications-off")), useUnmergedTree = true).assertExists()
        onNode(hasText("Notifications are off for Lattice") and hasAnyAncestor(hasTestTag("notifications-off"))).assertExists()
    }

    @Test fun offRowOpensSettings() = runComposeUiTest {
        val actions = RecordingReminders()
        setContent {
            LatticeTheme {
                RemindersContent(RemindersUiState(digestEnabled = true, notificationsOff = true, loaded = true), actions, {}, onOpenSettings = {
                    actions.calls +=
                        "open"
                })
            }
        }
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
        setContent { LatticeTheme { RemindersContent(RemindersUiState(digestEnabled = true, loaded = true), actions, {}) } }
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
