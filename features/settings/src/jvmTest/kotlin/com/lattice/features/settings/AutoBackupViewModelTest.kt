package com.lattice.features.settings

import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.time.FixedAppClock
import kotlinx.coroutines.Dispatchers
import com.lattice.core.ui.components.StatusKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.testing.FakeBackupTransfer
import com.lattice.core.data.testing.InMemoryPhotoStore
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.days
import com.lattice.core.data.time.AppClock

@OptIn(ExperimentalCoroutinesApi::class)
class AutoBackupViewModelTest {
    private val clock = FixedAppClock(Instant.parse("2026-12-05T03:30:00Z"), TimeZone.of("America/Chicago"))
    private lateinit var db: LatticeDatabase
    private lateinit var settings: FakeAutoBackupSettings
    private lateinit var vm: DataViewModel

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        settings = FakeAutoBackupSettings()
        vm = DataViewModel(FakeBackupTransfer(), JournalRepository(db, clock, InMemoryPhotoStore()), clock, settings, PhotoRecoveryStatus { false })
    }

    @AfterTest fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test fun lastRunLeftOutPhotosShowOnTheDataScreen() {
        assertEquals(0, vm.autoBackup.value.photosLeftOut)
        settings.simulateLeftOut(3)
        assertEquals(3, vm.autoBackup.value.photosLeftOut)
        assertEquals("3 photos couldn't be included", vm.autoBackup.value.leftOutMessage.english())
        settings.simulateLeftOut(0)
        assertEquals(null, vm.autoBackup.value.leftOutMessage.english())
    }

    @Test fun startsWithNoFolder() {
        val s = vm.autoBackup.value
        assertNull(s.folderUri)
        assertNull(s.lastBackup)
        assertEquals(false, s.folderLost)
        assertNull(s.error.english())
    }

    @Test fun choosingAFolderStoresIt() {
        vm.chooseBackupFolder("content://tree/backups")
        assertEquals(listOf<String?>("content://tree/backups"), settings.setCalls)
        assertEquals("content://tree/backups", vm.autoBackup.value.folderUri)
    }

    @Test fun clearingTheFolderStoresNull() {
        vm.chooseBackupFolder("content://tree/backups")
        vm.clearBackupFolder()
        assertEquals(listOf("content://tree/backups", null), settings.setCalls)
        assertNull(vm.autoBackup.value.folderUri)
    }

    @Test fun lastBackupIsShownInTheClocksZone() {
        settings.simulateBackup(Instant.parse("2026-12-05T03:30:00Z"))
        // 03:30 UTC is 21:30 on Dec 4 in Chicago.
        assertEquals("2026-12-04 21:30", vm.autoBackup.value.lastBackupText)
    }

    @Test fun lostFolderShowsTheMessage() {
        vm.chooseBackupFolder("content://tree/backups")
        settings.simulateLost()
        val s = vm.autoBackup.value
        assertNull(s.folderUri)
        assertTrue(s.folderLost)
        assertEquals("Backup folder no longer available \u2014 choose it again", s.lostMessage.english())
    }

    @Test fun choosingAgainClearsTheLostMessage() {
        settings.simulateLost()
        vm.chooseBackupFolder("content://tree/new")
        assertEquals(false, vm.autoBackup.value.folderLost)
        assertNull(vm.autoBackup.value.lostMessage.english())
    }

    @Test fun failureToStoreIsReported() {
        settings.failNextSet = SecurityException("no permission")
        vm.chooseBackupFolder("content://tree/backups")
        assertNull(vm.autoBackup.value.folderUri)
        assertTrue(vm.autoBackup.value.error.english()!!.startsWith("Could not use that folder"))
        vm.clearBackupFolderError()
        assertNull(vm.autoBackup.value.error.english())
    }

    @Test fun aReadFailureShowsAnErrorAndRetryReadsAgain() {
        settings.failReads = true
        val flaky = DataViewModel(FakeBackupTransfer(), JournalRepository(db, clock, InMemoryPhotoStore()), clock, settings, PhotoRecoveryStatus { false })
        assertTrue(flaky.autoBackup.value.loadError)
        settings.failReads = false
        flaky.retryAutoBackupLoad()
        assertEquals(false, flaky.autoBackup.value.loadError)
        assertNull(flaky.autoBackup.value.folderUri)
    }

    @Test fun stoppedBackupShowsAWarning() {
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-11-01T00:00:00Z"))
        // 5 days before the clock; 03:30 UTC is 21:30 the day before in Chicago.
        settings.simulateBackup(Instant.parse("2026-11-30T03:30:00Z"))
        assertEquals("Automatic backups have stopped. Last backup: 2026-11-29 21:30.", vm.autoBackup.value.stoppedMessage.english())
    }

    @Test fun stoppedBackupMentionsTheLastFailure() {
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-11-01T00:00:00Z"))
        settings.simulateBackup(Instant.parse("2026-11-30T03:30:00Z"))
        settings.simulateFailure(Instant.parse("2026-12-04T12:00:00Z"))
        assertEquals(
            "Automatic backups have stopped. Last backup: 2026-11-29 21:30. The last try failed on 2026-12-04.",
            vm.autoBackup.value.stoppedMessage.english(),
        )
    }

    @Test fun neverBackedUpWarning() {
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-12-01T03:30:00Z"))
        assertEquals("No automatic backup yet.", vm.autoBackup.value.stoppedMessage.english())
    }

    @Test fun freshBackupShowsNoWarning() {
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-11-01T00:00:00Z"))
        settings.simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
        assertNull(vm.autoBackup.value.stoppedMessage.english())
    }

    @Test fun resumingAfterDaysShowsTheStoppedMessage() {
        val moving = MovableClock(Instant.parse("2026-12-05T03:30:00Z"), TimeZone.of("America/Chicago"))
        val model = DataViewModel(FakeBackupTransfer(), JournalRepository(db, moving, InMemoryPhotoStore()), moving, settings, PhotoRecoveryStatus { false })
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-12-04T03:30:00Z"))
        assertNull(model.autoBackup.value.stoppedMessage.english())
        moving.instant = Instant.parse("2026-12-09T03:30:00Z")
        model.recheckBackupHealth()
        assertEquals("No automatic backup yet.", model.autoBackup.value.stoppedMessage.english())
        model.viewModelScope.cancel()
    }
    private fun statusFor(setup: FakeAutoBackupSettings.() -> Unit): Pair<StatusKind?, String?>? {
        val stored = FakeAutoBackupSettings().apply(setup)
        val model = DataViewModel(FakeBackupTransfer(), JournalRepository(db, clock, InMemoryPhotoStore()), clock, stored, PhotoRecoveryStatus { false })
        return model.autoBackup.value.status?.let { it.kind to it.text.english() }.also { model.viewModelScope.cancel() }
    }

    /**
     * CodeRabbit on #184: a failed try newer than the last backup always shows as stopped or as a
     * recent failure, never as neither, even when the cutoff falls between two readings of the clock.
     * The clock moves a day per reading; each [shift] puts the cutoff after a different reading.
     */
    @Test fun aFailureShowsAsStoppedOrRecentWhateverTheClockDoes() {
        for (shift in 0..8) {
            val start = Instant.parse("2026-12-05T00:00:00Z")
            val ticking = object : AppClock {
                var at = start
                override fun now() = at.also { at += 1.days }
                override fun timeZone() = TimeZone.UTC
            }
            val last = start - 3.days + (shift + 0.5).days
            val stored = FakeAutoBackupSettings().apply {
                simulateFolder("content://tree/b", last - 1.days)
                simulateBackup(last)
                simulateFailure(last + 1.hours)
            }
            val model = DataViewModel(FakeBackupTransfer(), JournalRepository(db, ticking, InMemoryPhotoStore()), ticking, stored, PhotoRecoveryStatus { false })
            val state = model.autoBackup.value
            model.viewModelScope.cancel()
            assertTrue(state.stoppedMessage != null || state.recentFailure != null, "shift $shift: neither stopped nor a recent failure")
        }
    }

    @Test fun recentFailureAfterTheLastBackup() {
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-11-01T00:00:00Z"))
        settings.simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
        settings.simulateFailure(Instant.parse("2026-12-04T12:00:00Z"))
        assertEquals(Instant.parse("2026-12-04T12:00:00Z"), vm.autoBackup.value.recentFailure)
    }

    @Test fun noRecentFailureBeforeTheLastBackup() {
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-11-01T00:00:00Z"))
        settings.simulateFailure(Instant.parse("2026-12-03T12:00:00Z"))
        settings.simulateBackup(Instant.parse("2026-12-04T03:30:00Z"))
        assertNull(vm.autoBackup.value.recentFailure)
    }

    /** The stopped message already names the last failed try: the failure is not said twice. */
    @Test fun recentFailureIsNullWhenStopped() {
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-11-01T00:00:00Z"))
        settings.simulateBackup(Instant.parse("2026-11-30T03:30:00Z"))
        settings.simulateFailure(Instant.parse("2026-12-04T12:00:00Z"))
        assertNull(vm.autoBackup.value.recentFailure)
        assertEquals(StatusKind.Problem, vm.autoBackup.value.status?.kind)
    }

    @Test fun aFailureWithNoBackupYetIsRecent() {
        settings.simulateFolder("content://tree/backups", Instant.parse("2026-12-04T00:00:00Z"))
        settings.simulateFailure(Instant.parse("2026-12-04T12:00:00Z"))
        assertEquals(Instant.parse("2026-12-04T12:00:00Z"), vm.autoBackup.value.recentFailure)
        assertEquals(
            StatusKind.Attention to "Last backup: none yet. The last try failed on 2026-12-04.",
            vm.autoBackup.value.status?.let { it.kind to it.text.english() },
        )
    }

    /** #171: the seven states, the first that applies, as on the Settings home. */
    @Test fun theStatusPerState() {
        val longAgo = Instant.parse("2026-11-01T00:00:00Z")
        assertNull(statusFor { failReads = true })
        assertNull(statusFor { })
        assertEquals(StatusKind.Problem to "Backup folder no longer available \u2014 choose it again", statusFor { simulateLost() })
        assertEquals(
            StatusKind.Problem to "Automatic backups have stopped. Last backup: 2026-11-29 21:30.",
            statusFor { simulateFolder("content://tree/b", longAgo); simulateBackup(Instant.parse("2026-11-30T03:30:00Z")) },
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
            statusFor { simulateFolder("content://tree/b", longAgo); simulateBackup(Instant.parse("2026-12-04T03:30:00Z")); simulateLeftOut(3) },
        )
        assertEquals(
            StatusKind.Good to "Last backup: 2026-12-03 21:30",
            statusFor { simulateFolder("content://tree/b", longAgo); simulateBackup(Instant.parse("2026-12-04T03:30:00Z")) },
        )
        assertEquals(null to "Last backup: none yet", statusFor { simulateFolder("content://tree/b", Instant.parse("2026-12-04T00:00:00Z")) })
    }
}
