package com.lattice.features.settings

import androidx.lifecycle.viewModelScope
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.ui.components.StatusKind
import com.lattice.features.settings.encryption.FakeBackupEncryption
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.TimeZone

/** Which state applies is [BackupHealthTest]'s; this is the card's words and what its buttons do. */
@OptIn(ExperimentalCoroutinesApi::class)
class AutoBackupViewModelTest {
    private val clock = FixedAppClock(Instant.parse("2026-12-05T03:30:00Z"), TimeZone.of("America/Chicago"))
    private lateinit var settings: FakeAutoBackupSettings
    private lateinit var vm: AutoBackupViewModel
    private val encryption = FakeBackupEncryption()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        settings = FakeAutoBackupSettings()
        vm = AutoBackupViewModel(settings, clock, encryption)
    }

    @AfterTest fun tearDown() {
        vm.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test fun startsOff() =
        assertEquals(AutoBackupUiState(summary = BackupSummary.Off), vm.state.value)

    @Test fun choosingAFolderStoresIt() {
        vm.chooseFolder("content://tree/backups")
        assertEquals(listOf<String?>("content://tree/backups"), settings.setCalls)
        assertEquals("content://tree/backups", vm.state.value.folderUri)
    }

    @Test fun turningOffStoresNull() {
        vm.chooseFolder("content://tree/backups")
        vm.turnOff()
        assertEquals(listOf("content://tree/backups", null), settings.setCalls)
        assertNull(vm.state.value.folderUri)
    }

    @Test fun choosingAgainAfterALostFolderClearsTheMessage() {
        settings.simulateLost()
        assertEquals(BackupSummary.FolderLost, vm.state.value.summary)
        vm.chooseFolder("content://tree/new")
        assertEquals(BackupSummary.FirstSoon, vm.state.value.summary)
    }

    @Test fun failureToStoreIsReportedUntilTheNextTry() {
        settings.failNextSet = SecurityException("no permission")
        vm.chooseFolder("content://tree/backups")
        assertNull(vm.state.value.folderUri)
        assertTrue(vm.state.value.error.english()!!.startsWith("Could not use that folder"))
        vm.chooseFolder("content://tree/backups")
        assertNull(vm.state.value.error)
    }

    @Test fun aReadFailureShowsAnErrorAndRetryReadsAgain() {
        settings.failReads = true
        val flaky = AutoBackupViewModel(settings, clock, encryption)
        assertEquals(AutoBackupUiState(loadError = true), flaky.state.value)
        settings.failReads = false
        flaky.retryLoad()
        assertEquals(AutoBackupUiState(summary = BackupSummary.Off), flaky.state.value)
        flaky.viewModelScope.cancel()
    }

    @Test fun resumingAfterDaysShowsThatBackupsStopped() {
        val moving = MovableClock(Instant.parse("2026-12-05T03:30:00Z"), TimeZone.of("America/Chicago"))
        val model = AutoBackupViewModel(settings, moving, encryption)
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-12-04T03:30:00Z"))
        assertEquals(BackupSummary.FirstSoon, model.state.value.summary)
        moving.instant = Instant.parse("2026-12-09T03:30:00Z")
        model.recheckHealth()
        assertEquals(BackupSummary.Stopped(null, null), model.state.value.summary)
        model.viewModelScope.cancel()
    }

    private fun statusFor(setup: FakeAutoBackupSettings.() -> Unit): Pair<StatusKind?, String?>? {
        val stored = FakeAutoBackupSettings().apply(setup)
        val model = AutoBackupViewModel(stored, clock, encryption)
        return model.state.value.status?.let { it.kind to it.text.english() }.also { model.viewModelScope.cancel() }
    }

    /** Only a backup made since then: one from before encryption was turned on is not encrypted. */
    @Test fun theLastBackupSaysEncryptedOnlyIfItIs() {
        val on = Instant.parse("2026-12-04T12:00:00Z")
        encryption.state.value = EncryptionState.On(on, on)
        val before = statusFor {
            simulateFolder("content://tree/b", Instant.parse("2026-12-01T03:30:00Z"))
            simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
        }
        assertEquals(StatusKind.Good to "Last backup: 2026-12-03 21:30", before)
        val after = statusFor {
            simulateFolder("content://tree/b", Instant.parse("2026-12-01T03:30:00Z"))
            simulateBackup(Instant.parse("2026-12-05T03:20:00Z"))
        }
        assertEquals(StatusKind.Good to "Last backup: 2026-12-04 21:20 \u00b7 encrypted", after)
    }

    /** #171: the card's words for each state, with times in the clock's zone (03:30 UTC is 21:30 the day before in Chicago). */
    @Test fun theStatusPerState() {
        val longAgo = Instant.parse("2026-11-01T00:00:00Z")
        assertNull(statusFor { failReads = true })
        assertNull(statusFor { })
        assertEquals(StatusKind.Problem to "Backup folder no longer available \u2014 choose it again", statusFor { simulateLost() })
        assertEquals(
            StatusKind.Problem to "Automatic backups have stopped. Last backup: 2026-11-29 21:30.",
            statusFor {
                simulateFolder("content://tree/b", longAgo)
                simulateBackup(Instant.parse("2026-11-30T03:30:00Z"))
            },
        )
        assertEquals(
            StatusKind.Problem to "Automatic backups have stopped. Last backup: 2026-11-29 21:30. The last try failed on 2026-12-04.",
            statusFor {
                simulateFolder("content://tree/b", longAgo)
                simulateBackup(Instant.parse("2026-11-30T03:30:00Z"))
                simulateFailure(Instant.parse("2026-12-04T12:00:00Z"))
            },
        )
        assertEquals(
            StatusKind.Problem to "No automatic backup yet.",
            statusFor { simulateFolder("content://tree/b", Instant.parse("2026-12-01T03:30:00Z")) },
        )
        assertEquals(
            StatusKind.Attention to "Last backup: none yet. The last try failed on 2026-12-04.",
            statusFor {
                simulateFolder("content://tree/b", Instant.parse("2026-12-04T00:00:00Z"))
                simulateFailure(Instant.parse("2026-12-04T12:00:00Z"))
            },
        )
        assertEquals(
            StatusKind.Attention to "Last backup: 2026-12-03 21:30. The last try failed on 2026-12-04.",
            statusFor {
                simulateFolder("content://tree/b", longAgo)
                simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
                simulateFailure(Instant.parse("2026-12-04T12:00:00Z"))
            },
        )
        assertEquals(
            StatusKind.Attention to "Last backup: 2026-12-03 21:30 \u00b7 3 photos couldn't be included",
            statusFor {
                simulateFolder("content://tree/b", longAgo)
                simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
                simulateLeftOut(3)
            },
        )
        assertEquals(
            StatusKind.Good to "Last backup: 2026-12-03 21:30",
            statusFor {
                simulateFolder("content://tree/b", longAgo)
                simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
            },
        )
        assertEquals(null to "Last backup: none yet", statusFor { simulateFolder("content://tree/b", Instant.parse("2026-12-04T00:00:00Z")) })
    }
}
