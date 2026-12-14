package com.lattice.features.settings

import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.Flow
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class BackupHealthTest {
    private val now = Instant.parse("2026-12-13T12:00:00Z")
    private val folder = "content://tree/backups"

    @Test fun noFolderIsNeverStopped() =
        assertFalse(backupStopped(null, now - 30.days, now - 30.days, now))

    @Test fun recentBackupIsFine() =
        assertFalse(backupStopped(folder, now - 2.days, now - 30.days, now))

    @Test fun backupOlderThanThreeDaysIsStopped() =
        assertTrue(backupStopped(folder, now - 3.days - 1.minutes, now - 30.days, now))

    @Test fun noBackupFourDaysAfterChoosingTheFolderIsStopped() =
        assertTrue(backupStopped(folder, null, now - 4.days, now))

    @Test fun noBackupOneDayAfterChoosingTheFolderIsFine() =
        assertFalse(backupStopped(folder, null, now - 1.days, now))

    @Test fun unknownStartIsNotReported() =
        assertFalse(backupStopped(folder, null, null, now))

    @Test fun aRecheckSeesTimePass() = runBlocking {
        val settings = FakeAutoBackupSettings()
        settings.simulateFolder(folder, now - 2.days)
        val clock = MovableClock(now)
        val recheck = MutableStateFlow(0)
        val seen = mutableListOf<Boolean>()
        val job = launch(Dispatchers.Unconfined) { backupStoppedFlow(settings, clock, recheck).collect { seen += it } }
        clock.instant = now + 2.days
        recheck.value++
        job.cancel()
        assertEquals(listOf(false, true), seen)
    }

    @Test fun aFailedReadIsRetriedOnTheNextRecheck() = runBlocking {
        val stored = FakeAutoBackupSettings()
        stored.simulateFolder(folder, now - 4.days)
        var reads = 0
        // The first read fails, as a DataStore read can; later reads work.
        val settings = object : AutoBackupSettings by stored {
            override val folderUri: Flow<String?> = flow {
                if (reads++ == 0) throw IllegalStateException("read failed")
                emitAll(stored.folderUri)
            }
        }
        val recheck = MutableStateFlow(0)
        val seen = mutableListOf<Boolean>()
        val job = launch(Dispatchers.Unconfined) { backupStoppedFlow(settings, MovableClock(now), recheck).collect { seen += it } }
        recheck.value++
        job.cancel()
        assertEquals(listOf(false, true), seen)
    }
}
