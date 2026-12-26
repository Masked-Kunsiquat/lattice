package com.lattice.features.settings

import androidx.lifecycle.viewModelScope
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.ui.components.StatusKind
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/** Which state applies is [BackupHealthTest]'s; this is the card's words and what its buttons do. */
@OptIn(ExperimentalCoroutinesApi::class)
class AutoBackupViewModelTest {
    private val clock = FixedAppClock(Instant.parse("2026-12-05T03:30:00Z"), TimeZone.of("America/Chicago"))
    private lateinit var settings: FakeAutoBackupSettings
    private lateinit var vm: AutoBackupViewModel

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        settings = FakeAutoBackupSettings()
        vm = AutoBackupViewModel(settings, clock)
    }

    @AfterTest fun tearDown() {
        vm.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test fun startsOff() =
        assertEquals(AutoBackupUiState(summary = BackupSummary.Off, today = LocalDate(2026, 12, 4)), vm.state.value)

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
        val flaky = AutoBackupViewModel(settings, clock)
        assertEquals(AutoBackupUiState(loadError = true), flaky.state.value)
        settings.failReads = false
        flaky.retryLoad()
        assertEquals(AutoBackupUiState(summary = BackupSummary.Off, today = LocalDate(2026, 12, 4)), flaky.state.value)
        flaky.viewModelScope.cancel()
    }

    @Test fun resumingAfterDaysShowsThatBackupsStopped() {
        val moving = MovableClock(Instant.parse("2026-12-05T03:30:00Z"), TimeZone.of("America/Chicago"))
        val model = AutoBackupViewModel(settings, moving)
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-12-04T03:30:00Z"))
        assertEquals(BackupSummary.FirstSoon, model.state.value.summary)
        moving.instant = Instant.parse("2026-12-09T03:30:00Z")
        model.recheckHealth()
        assertEquals(BackupSummary.Stopped(null, null), model.state.value.summary)
        model.viewModelScope.cancel()
    }

    private fun statusFor(setup: FakeAutoBackupSettings.() -> Unit): Pair<StatusKind?, String?>? {
        val stored = FakeAutoBackupSettings().apply(setup)
        val model = AutoBackupViewModel(stored, clock)
        return model.state.value.status?.let { it.kind to it.text.english() }.also { model.viewModelScope.cancel() }
    }

    @Test fun theLastBackupSaysWhetherItIsEncrypted() {
        for ((encrypted, words) in listOf(false to "", true to " \u00b7 encrypted")) {
            val status = statusFor {
                simulateFolder("content://tree/b", Instant.parse("2026-12-01T03:30:00Z"))
                simulateBackup(Instant.parse("2026-12-05T03:20:00Z"), encrypted)
            }
            assertEquals(StatusKind.Good to "Last backup: Dec 4, 9:20 PM$words", status)
        }
    }

    @Test fun readableBackupsAreCountedAgainAfterEachBackup() {
        assertEquals(0, vm.state.value.readable)
        settings.readable = 7
        settings.simulateFolder("content://tree/b", Instant.parse("2026-12-01T03:30:00Z"))
        settings.simulateBackup(Instant.parse("2026-12-05T03:20:00Z"), isEncrypted = true)
        assertEquals(7, vm.state.value.readable)
        settings.readable = 6 // one deleted in another app
        vm.recheckHealth()
        assertEquals(6, vm.state.value.readable)
        settings.failReadable = IllegalStateException("gone")
        vm.recheckHealth()
        assertEquals(0, vm.state.value.readable)
    }

    @Test fun deletingSaysWhatIsLeft() {
        val folder = "content://tree/b"
        settings.simulateFolder(folder, Instant.parse("2026-12-01T03:30:00Z"))
        settings.readable = 7
        vm.recheckHealth()
        settings.stuck = 2
        vm.deleteReadable(folder)
        assertEquals(2, vm.state.value.readable)
        assertEquals(StatusKind.Problem, vm.state.value.deleted?.kind)
        assertEquals("2 unencrypted backups couldn't be deleted. Try again, or delete them with your files app.", vm.state.value.deleted?.text.english())
        settings.stuck = 0
        vm.deleteReadable(folder)
        assertEquals(0, vm.state.value.readable)
        assertEquals("2 unencrypted backups deleted.", vm.state.value.deleted?.text.english())
        settings.failReadable = IllegalStateException("no access")
        vm.deleteReadable(folder)
        assertEquals("Couldn't delete the old backups: no access.", vm.state.value.deleted?.text.english())
        assertEquals(false, vm.state.value.deleting)
    }

    /** CodeRabbit on #219: neither a finished deletion nor a waiting one says anything about the next folder. */
    @Test fun aDeletionsResultStaysWithItsFolder() {
        val at = Instant.parse("2026-12-01T03:30:00Z")
        settings.simulateFolder("content://tree/a", at)
        settings.readable = 3
        vm.recheckHealth()
        vm.deleteReadable("content://tree/a")
        assertEquals("3 unencrypted backups deleted.", vm.state.value.deleted?.text.english())
        vm.recheckHealth()
        assertEquals("3 unencrypted backups deleted.", vm.state.value.deleted?.text.english())
        vm.turnOff()
        assertEquals(null, vm.state.value.deleted)

        vm.chooseFolder("content://tree/a")
        settings.readable = 3
        settings.holdDelete = CompletableDeferred()
        vm.deleteReadable("content://tree/a")
        vm.chooseFolder("content://tree/b")
        assertEquals(true, vm.state.value.deleting)
        settings.holdDelete!!.complete(Unit)
        assertEquals(false, vm.state.value.deleting)
        assertEquals(null, vm.state.value.deleted)
        assertEquals(3, vm.state.value.readable)
    }

    /** #171: the card's words for each state, with times in the clock's zone (03:30 UTC is 21:30 the day before in Chicago). */
    @Test fun theStatusPerState() {
        val longAgo = Instant.parse("2026-11-01T00:00:00Z")
        assertNull(statusFor { failReads = true })
        assertNull(statusFor { })
        assertEquals(StatusKind.Problem to "Backup folder no longer available \u2014 choose it again", statusFor { simulateLost() })
        assertEquals(
            StatusKind.Problem to "Automatic backups have stopped. Last backup: Nov 29, 9:30 PM.",
            statusFor {
                simulateFolder("content://tree/b", longAgo)
                simulateBackup(Instant.parse("2026-11-30T03:30:00Z"))
            },
        )
        assertEquals(
            StatusKind.Problem to "Automatic backups have stopped. Last backup: Nov 29, 9:30 PM. The last try failed on Dec 4.",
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
            StatusKind.Attention to "Last backup: none yet. The last try failed on Dec 4.",
            statusFor {
                simulateFolder("content://tree/b", Instant.parse("2026-12-04T00:00:00Z"))
                simulateFailure(Instant.parse("2026-12-04T12:00:00Z"))
            },
        )
        assertEquals(
            StatusKind.Attention to "Last backup: Dec 3, 9:30 PM. The last try failed on Dec 4.",
            statusFor {
                simulateFolder("content://tree/b", longAgo)
                simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
                simulateFailure(Instant.parse("2026-12-04T12:00:00Z"))
            },
        )
        assertEquals(
            StatusKind.Attention to "Last backup: Dec 3, 9:30 PM \u00b7 3 photos couldn't be included",
            statusFor {
                simulateFolder("content://tree/b", longAgo)
                simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
                simulateLeftOut(3)
            },
        )
        assertEquals(
            StatusKind.Good to "Last backup: Dec 3, 9:30 PM",
            statusFor {
                simulateFolder("content://tree/b", longAgo)
                simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
            },
        )
        assertEquals(null to "Last backup: none yet", statusFor { simulateFolder("content://tree/b", Instant.parse("2026-12-04T00:00:00Z")) })
    }
}
