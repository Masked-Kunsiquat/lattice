package com.lattice.features.settings

import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.time.FixedAppClock
import kotlinx.coroutines.Dispatchers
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
}
