package com.lattice.backup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.lattice.core.data.time.FixedAppClock
import com.lattice.features.settings.ReadableDeleted
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupFolderStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val now = Instant.parse("2026-12-25T12:00:00Z")

    private class FakeSystem : BackupFolderSystem {
        val held = mutableSetOf<String>()
        var jobQueued = false
        var refuse = false
        var onRelease: () -> Unit = {}

        override fun takeAccess(uri: String) {
            if (refuse) throw SecurityException("not granted")
            held += uri
        }

        override fun releaseAccess(uri: String) {
            onRelease()
            held -= uri
        }

        override fun setDailyJob(on: Boolean) {
            jobQueued = on
        }

        var runs = 0
        val opened = mutableListOf<String>()
        var folder: BackupFolder<*>? = null

        override fun open(uri: String): BackupFolder<*> {
            opened += uri
            return folder!!
        }

        override fun runNow() {
            runs++
        }
    }

    private val system = FakeSystem()
    private val store = BackupFolderStore(
        PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("auto_backup.preferences_pb") },
        system,
        FixedAppClock(now, TimeZone.UTC),
    )

    @After fun tearDown() = scope.cancel()

    @Test fun aFolderHoldsItsAccessAndTheDailyJob() = runBlocking {
        store.setFolder("a")
        assertEquals("a", store.folderUri.first())
        assertEquals(now, store.folderSetAt.first())
        store.setFolder("b")
        assertEquals(setOf("b"), system.held)
        assertTrue(system.jobQueued)
        store.setFolder(null)
        assertNull(store.folderUri.first())
        assertEquals(emptySet<String>(), system.held)
        assertFalse(system.jobQueued)
    }

    /** Until a backup has come out encrypted, the readable ones are the backups. */
    @Test fun readableBackupsCountOnlyOnceTheLastOneIsEncrypted() = runBlocking {
        store.setFolder("a")
        store.recordSuccess("a", now, photosLeftOut = 0, encrypted = false)
        assertEquals(0, store.readableBackups("a"))
        assertEquals(0, store.deleteReadableBackups("a").deleted)
        assertEquals(emptyList<String>(), system.opened)
        store.setFolder(null)
        assertEquals(0, store.readableBackups("a"))
    }

    /** The older ones may be the only ones that have those photos. */
    @Test fun nothingIsOfferedForDeletionWhileThePhotosAreNotAllThere() = runBlocking {
        store.setFolder("a")
        store.recordSuccess("a", now, photosLeftOut = 2, encrypted = true)
        assertEquals(0, store.readableBackups("a"))
        assertEquals(ReadableDeleted(0, 0), store.deleteReadableBackups("a"))
        assertEquals(emptyList<String>(), system.opened)
    }

    /** An empty journal's daily backups would push the lost one's out of the folder. */
    @Test fun afterTheJournalIsLostTheFolderIsLeftAlone() = runBlocking {
        store.stopAfterJournalLost()
        assertFalse(store.folderLost.first())
        store.setFolder("a")
        store.stopAfterJournalLost()
        assertNull(store.folderUri.first())
        assertTrue(store.folderLost.first())
        assertFalse(system.jobQueued)
    }

    /** CodeRabbit on #219: the deletion waits for a backup, and another folder is chosen meanwhile. */
    @Test fun aDeletionNeverReachesAnotherFolder() = runBlocking {
        store.setFolder("a")
        store.recordSuccess("a", now, photosLeftOut = 0, encrypted = true)
        val deletion = oneAtATime.withLock {
            val waiting = async(Dispatchers.IO, CoroutineStart.UNDISPATCHED) { store.deleteReadableBackups("a") }
            store.setFolder("b")
            waiting
        }
        assertEquals(ReadableDeleted(0, 0), deletion.await())
        assertEquals(emptyList<String>(), system.opened)
    }

    @Test fun aBackupNowNeedsAFolder() = runBlocking {
        store.backUpNow()
        assertEquals(0, system.runs)
        store.setFolder("a")
        store.backUpNow()
        assertEquals(1, system.runs)
    }

    @Test fun choosingTheSameFolderAgainKeepsItsAccess() = runBlocking {
        store.setFolder("a")
        store.setFolder("a")
        assertEquals(setOf("a"), system.held)
    }

    @Test fun aRefusedFolderChangesNothing() {
        runBlocking { store.setFolder("a") }
        system.refuse = true
        assertThrows(SecurityException::class.java) { runBlocking { store.setFolder("b") } }
        assertEquals("a", runBlocking { store.folderUri.first() })
        assertEquals(setOf("a"), system.held)
        assertTrue(system.jobQueued)
    }

    @Test fun aLostFolderIsClearedAndFlagged() = runBlocking {
        store.setFolder("a")
        store.markLost("a")
        assertNull(store.folderUri.first())
        assertTrue(store.folderLost.first())
        assertEquals(emptySet<String>(), system.held)
        assertFalse(system.jobQueued)
    }

    /** A run still failing on the old folder must not switch off the one just chosen in its place. */
    @Test fun aRunOnTheOldFolderLeavesTheNewOneAlone() = runBlocking {
        store.setFolder("old")
        store.setFolder("new")
        store.markLost("old")
        store.recordFailure("old", now + 1.hours)
        store.recordSuccess("old", now + 1.hours, photosLeftOut = 2, encrypted = true)
        assertEquals("new", store.folderUri.first())
        assertFalse(store.folderLost.first())
        assertNull(store.lastFailure.first())
        assertNull(store.lastBackup.first())
        assertEquals(0, store.lastPhotosLeftOut.first())
        assertEquals(setOf("new"), system.held)
        assertTrue(system.jobQueued)
    }

    @Test fun aRunOnTheChosenFolderIsRecorded() = runBlocking {
        store.setFolder("a")
        store.recordFinishedTmp("x.tmp")
        store.recordFailure("a", now)
        assertEquals(now, store.lastFailure.first())
        store.recordSuccess("a", now + 1.hours, photosLeftOut = 2, encrypted = true)
        assertEquals(now + 1.hours, store.lastBackup.first())
        assertEquals(2, store.lastPhotosLeftOut.first())
        assertTrue(store.lastEncrypted.first())
        assertNull(store.finishedTmp())
    }

    /** CodeRabbit on #204: a folder chosen while another change is half done still gets its daily job. */
    @Test fun aChoiceDuringTurningOffWins() = runBlocking {
        store.setFolder("a")
        val turningOff = CompletableDeferred<Unit>()
        val chosen = CompletableDeferred<Unit>()
        system.onRelease = {
            system.onRelease = {}
            turningOff.complete(Unit)
            // Long enough for an unguarded choice to finish; a guarded one waits its turn.
            runBlocking { withTimeoutOrNull(500) { chosen.await() } }
        }
        val off = launch(Dispatchers.IO) { store.setFolder(null) }
        val on = launch(Dispatchers.IO) {
            turningOff.await()
            store.setFolder("b")
            chosen.complete(Unit)
        }
        joinAll(off, on)
        assertEquals("b", store.folderUri.first())
        assertTrue(system.jobQueued)
    }
}
