package com.lattice.features.settings

import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.ExportReport
import com.lattice.core.data.backup.PreparedImport
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.testing.FakeBackupTransfer
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.time.FixedAppClock
import androidx.room.execSQL
import androidx.room.useWriterConnection
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class DataViewModelTest {
    // 03:30 UTC on Dec 5 is still Dec 4 in Chicago: the file name follows the clock's zone.
    private val clock = FixedAppClock(Instant.parse("2026-12-05T03:30:00Z"), TimeZone.of("America/Chicago"))
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var backup: BackupRepository
    private lateinit var transfer: FakeBackupTransfer
    private lateinit var vm: DataViewModel

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        backup = BackupRepository(db, clock)
        transfer = FakeBackupTransfer()
        vm = DataViewModel(transfer, journal, clock, FakeAutoBackupSettings(), PhotoRecoveryStatus { false })
        await {
            PeopleRepository(db, journal, clock).create("Sam", "sam")
            journal.saveCheckIn(CheckInDraft(Mood(0.5, null), emptyList(), emptyList(), "first"))
        }
    }

    @AfterTest fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun texts(): List<String> = await { journal.timeline().first().map { it.text } }

    private fun prepared(photos: Int = 0, staging: String? = "photos-import-1") =
        PreparedImport(await { backup.snapshot() }, photos, staging)

    private fun pick() = vm.importFrom { block -> block(BackupSource { -1 }) }

    private fun nullSink() = BackupSink { _, _, _ -> }

    @Test fun unfinishedPhotoRecoveryIsShown() {
        val pending = DataViewModel(transfer, journal, clock, FakeAutoBackupSettings(), PhotoRecoveryStatus { true })
        assertEquals(
            "Some photos are still being restored. Restart Lattice to try again.",
            await { pending.state.first { it.photoRecoveryMessage != null } }.photoRecoveryMessage,
        )
        assertNull(vm.state.value.photoRecoveryMessage)
    }

    @Test fun photoRecoveryIsAskedAgainOnRefresh() {
        var pending = false
        val model = DataViewModel(transfer, journal, clock, FakeAutoBackupSettings(), PhotoRecoveryStatus { pending })
        assertNull(model.state.value.photoRecoveryMessage)
        pending = true
        model.refreshPhotoRecovery()
        assertEquals(PHOTO_RECOVERY_PENDING_MESSAGE, await { model.state.first { it.photoRecoveryMessage != null } }.photoRecoveryMessage)
        pending = false
        model.refreshPhotoRecovery()
        assertNull(await { model.state.first { it.photoRecoveryMessage == null } }.photoRecoveryMessage)
    }

    @Test fun exportFileNameIsAZipDatedByTheClock() {
        assertEquals("lattice-export-2026-12-04.zip", vm.exportFileName())
    }

    @Test fun exportStreamsThroughTheTransfer() {
        var written = ByteArray(0)
        vm.export { block -> block(BackupSink { b, o, l -> written += b.copyOfRange(o, o + l) }) }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertEquals(1, transfer.exports)
        assertEquals("export", written.decodeToString())
        assertEquals("Export saved.", s.message)
    }

    @Test fun exportReportsLeftOutPhotos() {
        transfer.exportResult = DataResult.Success(ExportReport(photosLeftOut = 2))
        vm.export { block -> block(nullSink()) }
        assertEquals("Export saved. 2 photos couldn't be included.", await { vm.state.first { !it.busy && it.message != null } }.message)

        transfer.exportResult = DataResult.Success(ExportReport(photosLeftOut = 1))
        vm.export { block -> block(nullSink()) }
        assertEquals("Export saved. 1 photo couldn't be included.", await { vm.state.first { !it.busy && it.message?.contains("1 photo") == true } }.message)
    }

    @Test fun exportFailureIsReported() {
        vm.export { throw java.io.IOException("disk full") }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertTrue(s.message!!.startsWith("Export failed"), s.message)
    }

    @Test fun exportErrorResultIsReported() {
        transfer.exportResult = DataResult.Error(java.io.IOException("disk full"))
        vm.export { block -> block(nullSink()) }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertTrue(s.message!!.startsWith("Export failed: disk full"), s.message)
    }

    @Test fun exportErrorShowsTheRootCause() {
        transfer.exportResult = DataResult.Error(com.lattice.core.data.util.AppError.Unexpected(java.io.IOException("disk full")))
        vm.export { block -> block(nullSink()) }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertEquals("Export failed: disk full. Nothing was written.", s.message)
    }

    @Test fun refusedFileSaysWhyAndChangesNothing() {
        transfer.prepareResult = DataResult.Error(BackupFormatException("This file is not a Lattice export."))
        pick()
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertNull(s.pendingImport)
        assertEquals("This file is not a Lattice export. Nothing was changed.", s.message)
        assertTrue(transfer.committed.isEmpty())
    }

    @Test fun unreadableFileIsRefused() {
        vm.importFrom { throw java.io.IOException("gone") }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertNull(s.pendingImport)
        assertTrue(s.message!!.startsWith("Could not read"), s.message)
    }

    @Test fun importAsksWithCountsThenCommitsOnConfirm() {
        val p = prepared()
        transfer.prepareResult = DataResult.Success(p)
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals(ImportPreview(entries = 1, people = 1, trackers = 12), preview)
        assertEquals("Replace everything with: 1 entries, 1 people, 12 trackers?", preview.question)
        assertNull(preview.photoWarning)
        assertTrue(transfer.committed.isEmpty())

        vm.confirmImport()
        assertTrue(await { vm.state.first { it.imported } }.imported)
        assertEquals(listOf(p), transfer.committed)
        assertTrue(transfer.discarded.isEmpty())
    }

    @Test fun anImportHoldsBackFromConfirmUntilTheRestart() {
        // #28: leaving mid-commit would cancel it with the rows maybe replaced and no restart.
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        transfer.commitGate = gate
        transfer.prepareResult = DataResult.Success(prepared())
        pick()
        assertFalse(await { vm.state.first { it.pendingImport != null } }.holdsBack)
        vm.confirmImport()
        assertTrue(await { vm.state.first { it.committing } }.holdsBack)
        gate.complete(Unit)
        val done = await { vm.state.first { it.imported } }
        assertTrue(done.holdsBack) // the restart dialog: nothing may keep the old data
    }

    @Test fun aFailedImportLetsBackGoAgain() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        transfer.commitGate = gate
        transfer.commitResult = DataResult.Error(IllegalStateException("no"))
        transfer.prepareResult = DataResult.Success(prepared())
        pick()
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        assertTrue(await { vm.state.first { it.committing } }.holdsBack)
        gate.complete(Unit)
        val failed = await { vm.state.first { !it.busy && it.message != null } }
        assertFalse(failed.committing)
        assertFalse(failed.holdsBack)
    }

    @Test fun aCompletedImportSaysSo() {
        transfer.prepareResult = DataResult.Success(prepared())
        pick()
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        assertEquals("Import complete", await { vm.state.first { it.imported } }.importedMessage)
    }

    @Test fun anImportWhosePhotosAreStillBeingRestoredSaysSo() {
        var pending = false
        val model = DataViewModel(transfer, journal, clock, FakeAutoBackupSettings(), PhotoRecoveryStatus { pending })
        transfer.prepareResult = DataResult.Success(prepared())
        model.importFrom { block -> block(BackupSource { -1 }) }
        await { model.state.first { it.pendingImport != null } }
        pending = true // the commit succeeded but its swap is still pending
        model.confirmImport()
        assertEquals(
            "Import complete. Some photos are still being restored; Lattice will try again when it restarts.",
            await { model.state.first { it.imported } }.importedMessage,
        )
    }

    @Test fun importOfAPhotolessBackupWarnsAboutRemoval() {
        await { journal.saveEntry(null, EntryDraft("pics", null, clock.now(), listOf(PhotoRef("a", 10, 10), PhotoRef("b", 10, 10)))) }
        transfer.prepareResult = DataResult.Success(prepared(photos = 0))
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals("This backup has no photos: your 2 photos will be removed.", preview.photoWarning)
    }

    @Test fun singularPhotoWarning() {
        await { journal.saveEntry(null, EntryDraft("pic", null, clock.now(), listOf(PhotoRef("a", 10, 10)))) }
        transfer.prepareResult = DataResult.Success(prepared(photos = 0))
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals("This backup has no photos: your 1 photo will be removed.", preview.photoWarning)
    }

    @Test fun unreadablePhotoCountStillWarns() {
        val p = prepared(photos = 0)
        // The count query fails: its table is gone.
        await { db.useWriterConnection { c -> c.execSQL("DROP TABLE entry_photos") } }
        vm = DataViewModel(transfer, journal, clock, FakeAutoBackupSettings(), PhotoRecoveryStatus { false })
        transfer.prepareResult = DataResult.Success(p)
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals("This backup has no photos: your photos will be removed.", preview.photoWarning)
    }

    @Test fun readFailureAfterPrepareDiscardsTheStaging() {
        val p = prepared()
        transfer.prepareResult = DataResult.Success(p)
        vm.importFrom { block -> block(BackupSource { -1 }); throw java.io.IOException("close failed") }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertTrue(s.message!!.startsWith("Could not read"), s.message)
        assertNull(s.pendingImport)
        assertEquals(listOf(p), transfer.discarded)
    }

    @Test fun noWarningWhenTheBackupHasPhotosOrNoneExist() {
        await { journal.saveEntry(null, EntryDraft("pic", null, clock.now(), listOf(PhotoRef("a", 10, 10)))) }
        transfer.prepareResult = DataResult.Success(prepared(photos = 3))
        pick()
        assertNull(await { vm.state.first { it.pendingImport != null } }.pendingImport!!.photoWarning)
    }

    @Test fun noWarningWhenThereAreNoPhotosToLose() {
        transfer.prepareResult = DataResult.Success(prepared(photos = 0))
        pick()
        assertNull(await { vm.state.first { it.pendingImport != null } }.pendingImport!!.photoWarning)
    }

    @Test fun cancelDiscardsTheStaging() {
        val p = prepared()
        transfer.prepareResult = DataResult.Success(p)
        pick()
        await { vm.state.first { it.pendingImport != null } }
        vm.cancelImport()
        assertNull(vm.state.value.pendingImport)
        assertFalse(vm.state.value.imported)
        assertEquals(listOf(p), transfer.discarded)
        assertTrue(transfer.committed.isEmpty())
    }

    @Test fun cancelStillDiscardsWhenTheScreenGoesAway() {
        val p = prepared()
        transfer.prepareResult = DataResult.Success(p)
        pick()
        await { vm.state.first { it.pendingImport != null } }
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        transfer.discardGate = gate
        vm.cancelImport()
        // The ViewModel is cleared while the discard is still running.
        vm.viewModelScope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
        gate.complete(Unit)
        assertEquals(listOf(p), transfer.discarded)
    }

    @Test fun aSecondPickWithoutCancelDiscardsTheFirstAndConfirmCommitsTheSecond() {
        val first = prepared(staging = "photos-import-1")
        transfer.prepareResult = DataResult.Success(first)
        pick()
        await { vm.state.first { it.pendingImport != null } }
        val second = prepared(staging = "photos-import-2")
        transfer.prepareResult = DataResult.Success(second)
        pick()
        await { vm.state.first { it.pendingImport != null && !it.busy } }
        assertEquals(listOf(first), transfer.discarded)

        vm.confirmImport()
        await { vm.state.first { it.imported } }
        assertEquals(listOf(second), transfer.committed)
        assertEquals(listOf(first), transfer.discarded)
    }

    @Test fun aFailingDiscardNeverLeavesTheScreenBusy() {
        val first = prepared(staging = "photos-import-1")
        transfer.prepareResult = DataResult.Success(first)
        pick()
        await { vm.state.first { it.pendingImport != null && !it.busy } }
        transfer.discardFailure = java.io.IOException("cannot delete")
        transfer.prepareResult = DataResult.Success(prepared(staging = "photos-import-2"))
        pick()
        val s = await { vm.state.first { !it.busy } }
        assertNotNull(s.pendingImport)

        // A read that fails after staging discards what it staged; that discard fails too.
        vm.cancelImport()
        vm.importFrom { block -> block(BackupSource { -1 }); throw java.io.IOException("close failed") }
        val after = await { vm.state.first { !it.busy && it.message != null } }
        assertTrue(after.message!!.startsWith("Could not read the file"), after.message)
    }

    @Test fun aSecondPickDiscardsTheFirstStaging() {
        val first = prepared(staging = "photos-import-1")
        transfer.prepareResult = DataResult.Success(first)
        pick()
        await { vm.state.first { it.pendingImport != null } }
        transfer.prepareResult = DataResult.Success(prepared(staging = "photos-import-2"))
        vm.cancelImport()
        pick()
        await { vm.state.first { it.pendingImport != null } }
        assertEquals(listOf(first), transfer.discarded)
    }

    @Test fun failedCommitReportsAndDoesNotDiscard() {
        transfer.prepareResult = DataResult.Success(prepared())
        transfer.commitResult = DataResult.Error(IllegalStateException("database error"))
        pick()
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertFalse(s.imported)
        assertEquals("Import failed: database error. Nothing was changed.", s.message)
        assertTrue(transfer.discarded.isEmpty()) // the commit cleans up after itself
    }
}
