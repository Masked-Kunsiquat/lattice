package com.lattice.features.settings

import androidx.lifecycle.viewModelScope
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupPart
import com.lattice.core.data.backup.BackupProblem
import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.BackupTooLargeException
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.EncryptionUnreadableException
import com.lattice.core.data.backup.ExportForm
import com.lattice.core.data.backup.ExportReport
import com.lattice.core.data.backup.PreparedImport
import com.lattice.core.data.backup.lock.BackupLocks
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.data.testing.FakeBackupTransfer
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.components.StatusKind
import com.lattice.features.settings.encryption.FakeBackupEncryption
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class DataViewModelTest {
    // 03:30 UTC on Dec 5 is still Dec 4 in Chicago: the file name follows the clock's zone.
    private val clock = FixedAppClock(Instant.parse("2026-12-05T03:30:00Z"), TimeZone.of("America/Chicago"))
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var personPhotos: PersonPhotoRepository
    private val photoStore = InMemoryPhotoStore()
    private lateinit var backup: BackupRepository
    private lateinit var transfer: FakeBackupTransfer
    private lateinit var vm: DataViewModel
    private val encryption = FakeBackupEncryption()
    private var photosFreed = 0

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, photoStore)
        personPhotos = PersonPhotoRepository(db, journal, photoStore)
        backup = BackupRepository(db, clock)
        transfer = FakeBackupTransfer()
        vm = DataViewModel(transfer, journal, personPhotos, clock, PhotoRecoveryStatus { false }, encryption, { photosFreed++ })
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
        val pending = DataViewModel(transfer, journal, personPhotos, clock, PhotoRecoveryStatus { true }, encryption, { photosFreed++ })
        assertEquals(
            "Some photos are still being restored. Restart Lattice to try again.",
            await { pending.state.first { it.photoRecoveryMessage != null } }.photoRecoveryMessage.english(),
        )
        assertNull(vm.state.value.photoRecoveryMessage.english())
    }

    @Test fun photoRecoveryIsAskedAgainOnRefresh() {
        var pending = false
        val model = DataViewModel(transfer, journal, personPhotos, clock, PhotoRecoveryStatus { pending }, encryption, { photosFreed++ })
        assertNull(model.state.value.photoRecoveryMessage.english())
        pending = true
        model.refreshPhotoRecovery()
        assertEquals(
            "Some photos are still being restored. Restart Lattice to try again.",
            await {
                model.state.first { it.photoRecoveryMessage != null }
            }.photoRecoveryMessage.english(),
        )
        pending = false
        model.refreshPhotoRecovery()
        assertNull(await { model.state.first { it.photoRecoveryMessage == null } }.photoRecoveryMessage.english())
    }

    @Test fun exportFileNameIsAZipDatedByTheClock() {
        assertEquals("lattice-export-2026-12-04.zip", vm.newExport(ExportForm.AS_SET).fileName)
        for (state in listOf(EncryptionState.On(clock.now(), clock.now()), EncryptionState.Unreadable)) {
            encryption.state.value = state
            assertEquals("lattice-export-2026-12-04-encrypted.zip", vm.newExport(ExportForm.AS_SET).fileName)
            assertEquals("lattice-export-2026-12-04.zip", vm.newExport(ExportForm.PLAIN).fileName)
        }
    }

    @Test fun exportStreamsThroughTheTransfer() {
        var written = ByteArray(0)
        vm.export { block -> block(BackupSink { b, o, l -> written += b.copyOfRange(o, o + l) }) }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertEquals(1, transfer.exports)
        assertEquals("export", written.decodeToString())
        assertEquals("Export saved.", s.message.english())
    }

    @Test fun exportReportsLeftOutPhotos() {
        transfer.exportResult = DataResult.Success(ExportReport(photosLeftOut = 2))
        vm.export { block -> block(nullSink()) }
        assertEquals("Export saved. 2 photos couldn't be included.", await { vm.state.first { !it.busy && it.message != null } }.message.english())

        transfer.exportResult = DataResult.Success(ExportReport(photosLeftOut = 1))
        vm.export { block -> block(nullSink()) }
        assertEquals(
            "Export saved. 1 photo couldn't be included.",
            await {
                vm.state.first { !it.busy && it.message.english()?.contains("1 photo") == true }
            }.message.english(),
        )
    }

    @Test fun exportFailureIsReported() {
        vm.export { throw java.io.IOException("disk full") }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertTrue(s.message.english()!!.startsWith("Export failed"), s.message.english())
    }

    @Test fun exportErrorResultIsReported() {
        transfer.exportResult = DataResult.Error(java.io.IOException("disk full"))
        vm.export { block -> block(nullSink()) }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertTrue(s.message.english()!!.startsWith("Export failed: disk full"), s.message.english())
    }

    @Test fun exportErrorShowsTheRootCause() {
        transfer.exportResult = DataResult.Error(com.lattice.core.data.util.AppError.Unexpected(java.io.IOException("disk full")))
        vm.export { block -> block(nullSink()) }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertEquals("Export failed: disk full. Nothing was written.", s.message.english())
    }

    @Test fun refusedFileSaysWhyAndChangesNothing() {
        transfer.prepareResult = DataResult.Error(BackupFormatException(BackupProblem.NOT_LATTICE))
        pick()
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertNull(s.pendingImport)
        assertEquals("This file isn't a Lattice export. Nothing was changed.", s.message.english())
        assertTrue(transfer.committed.isEmpty())
    }

    /** #116: a refusal that comes back wrapped still reads once, with one period. */
    @Test fun aWrappedRefusalReadsOnce() {
        transfer.prepareResult = DataResult.Error(AppError.Unexpected(BackupFormatException(BackupProblem.DAMAGED_ZIP)))
        pick()
        val s = await { vm.state.first { !it.busy && it.message != null } }
        val text = s.message.english()!!
        assertEquals("This zip file is damaged, so it can't be imported. Nothing was changed.", text)
        assertTrue(".." !in text)
    }

    @Test fun unreadableFileIsRefused() {
        vm.importFrom { throw java.io.IOException("gone") }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertNull(s.pendingImport)
        assertTrue(s.message.english()!!.startsWith("Could not read"), s.message.english())
    }

    @Test fun importAsksWithCountsThenCommitsOnConfirm() {
        val p = prepared()
        transfer.prepareResult = DataResult.Success(p)
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals(ImportPreview(entries = 1, people = 1, trackers = 12), preview)
        assertEquals("Replace everything with: 1 entry, 1 person, 12 trackers?", preview.question.english())
        assertNull(preview.photoWarning.english())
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
        assertFalse(await { vm.state.first { it.imported } }.importPhotosPending)
    }

    @Test fun anImportWhosePhotosAreStillBeingRestoredSaysSo() {
        var pending = false
        val model = DataViewModel(transfer, journal, personPhotos, clock, PhotoRecoveryStatus { pending }, encryption, { photosFreed++ })
        transfer.prepareResult = DataResult.Success(prepared())
        model.importFrom { block -> block(BackupSource { -1 }) }
        await { model.state.first { it.pendingImport != null } }
        pending = true // the commit succeeded but its swap is still pending
        model.confirmImport()
        assertTrue(await { model.state.first { it.imported } }.importPhotosPending)
    }

    @Test fun importOfAPhotolessBackupWarnsAboutRemoval() {
        await { journal.saveEntry(null, EntryDraft("pics", null, clock.now(), listOf(PhotoRef("a", 10, 10), PhotoRef("b", 10, 10)))) }
        transfer.prepareResult = DataResult.Success(prepared(photos = 0))
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals("This backup has no photos: your 2 photos will be removed.", preview.photoWarning.english())
    }

    @Test fun singularPhotoWarning() {
        await { journal.saveEntry(null, EntryDraft("pic", null, clock.now(), listOf(PhotoRef("a", 10, 10)))) }
        transfer.prepareResult = DataResult.Success(prepared(photos = 0))
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals("This backup has no photos: your 1 photo will be removed.", preview.photoWarning.english())
    }

    @Test fun unreadablePhotoCountStillWarns() {
        val p = prepared(photos = 0)
        // The count query fails: its table is gone.
        await { db.useWriterConnection { c -> c.execSQL("DROP TABLE entry_photos") } }
        vm = DataViewModel(transfer, journal, personPhotos, clock, PhotoRecoveryStatus { false }, encryption, { photosFreed++ })
        transfer.prepareResult = DataResult.Success(p)
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals("This backup has no photos: your photos will be removed.", preview.photoWarning.english())
    }

    @Test fun readFailureAfterPrepareDiscardsTheStaging() {
        val p = prepared()
        transfer.prepareResult = DataResult.Success(p)
        vm.importFrom { block ->
            block(BackupSource { -1 })
            throw java.io.IOException("close failed")
        }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertTrue(s.message.english()!!.startsWith("Could not read"), s.message.english())
        assertNull(s.pendingImport)
        assertEquals(listOf(p), transfer.discarded)
    }

    @Test fun noWarningWhenTheBackupHasPhotosOrNoneExist() {
        await { journal.saveEntry(null, EntryDraft("pic", null, clock.now(), listOf(PhotoRef("a", 10, 10)))) }
        transfer.prepareResult = DataResult.Success(prepared(photos = 3))
        pick()
        assertNull(await { vm.state.first { it.pendingImport != null } }.pendingImport!!.photoWarning.english())
    }

    @Test fun noWarningWhenThereAreNoPhotosToLose() {
        transfer.prepareResult = DataResult.Success(prepared(photos = 0))
        pick()
        assertNull(await { vm.state.first { it.pendingImport != null } }.pendingImport!!.photoWarning.english())
    }

    /** Gives Sam (the one person the fixture creates) a photo, so people have one now. */
    private fun samGetsAPhoto() {
        await { personPhotos.set(1, byteArrayOf(1), SquareCrop(0f, 0f, 1f)) }
    }

    private fun withoutPeoplesPhotos(photos: Int) =
        PreparedImport(await { backup.snapshot() }.copy(personPhotos = emptyList()), photos, "photos-import-1")

    @Test fun aBackupWithoutPeoplesPhotosSaysSo() {
        await { journal.saveEntry(null, EntryDraft("pic", null, clock.now(), listOf(PhotoRef("a", 10, 10)))) }
        samGetsAPhoto()
        transfer.prepareResult = DataResult.Success(withoutPeoplesPhotos(photos = 1))
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals("This backup has no photos of people: 1 will be removed.", preview.photoWarning.english())
        assertEquals(PhotoLoss.PEOPLE to 1, preview.photoLoss to preview.photosRemoved)
    }

    @Test fun aBackupWithPeoplesPhotosDoesNot() {
        samGetsAPhoto()
        // The snapshot now holds Sam's photo, as a version 2 file does.
        transfer.prepareResult = DataResult.Success(prepared(photos = 1))
        pick()
        assertNull(await { vm.state.first { it.pendingImport != null } }.pendingImport!!.photoWarning.english())
    }

    @Test fun aBackupWithoutPeoplesPhotosIsFineWhenNoneExist() {
        await { journal.saveEntry(null, EntryDraft("pic", null, clock.now(), listOf(PhotoRef("a", 10, 10)))) }
        transfer.prepareResult = DataResult.Success(withoutPeoplesPhotos(photos = 1))
        pick()
        assertNull(await { vm.state.first { it.pendingImport != null } }.pendingImport!!.photoWarning.english())
    }

    @Test fun anUnreadablePeoplePhotoCountStillWarns() {
        val file = withoutPeoplesPhotos(photos = 1) // read before the table goes
        await { db.useWriterConnection { c -> c.execSQL("DROP TABLE person_photos") } }
        transfer.prepareResult = DataResult.Success(file)
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals("This backup has no photos of people: any you have will be removed.", preview.photoWarning.english())
    }

    @Test fun aBackupWithNoPhotosAtAllCountsPeoplesToo() {
        samGetsAPhoto()
        await { journal.saveEntry(null, EntryDraft("pic", null, clock.now(), listOf(PhotoRef("a", 10, 10)))) }
        transfer.prepareResult = DataResult.Success(withoutPeoplesPhotos(photos = 0))
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        // One warning, and its count covers both kinds.
        assertEquals("This backup has no photos: your 2 photos will be removed.", preview.photoWarning.english())
        assertEquals(PhotoLoss.ALL, preview.photoLoss)
    }

    /** The other way round: a file with people's photos only would remove every entry's photo. */
    @Test fun aBackupWithoutEntriesPhotosSaysSo() {
        samGetsAPhoto()
        val file = PreparedImport(await { backup.snapshot() }, 1, "photos-import-1")
        await { journal.saveEntry(null, EntryDraft("pic", null, clock.now(), listOf(PhotoRef("a", 10, 10), PhotoRef("b", 10, 10)))) }
        transfer.prepareResult = DataResult.Success(file)
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        // The entries' two, not Sam's.
        assertEquals("This backup has no photos from entries: 2 will be removed.", preview.photoWarning.english())
    }

    @Test fun anUnreadableEntryPhotoCountStillWarns() {
        samGetsAPhoto()
        val file = PreparedImport(await { backup.snapshot() }, 1, "photos-import-1")
        await { db.useWriterConnection { c -> c.execSQL("DROP TABLE entry_photos") } }
        transfer.prepareResult = DataResult.Success(file)
        pick()
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals("This backup has no photos from entries: any you have will be removed.", preview.photoWarning.english())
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
        vm.importFrom { block ->
            block(BackupSource { -1 })
            throw java.io.IOException("close failed")
        }
        val after = await { vm.state.first { !it.busy && it.message != null } }
        assertTrue(after.message.english()!!.startsWith("Could not read the file"), after.message.english())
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
        assertEquals("Import failed: database error. Nothing was changed.", s.message.english())
        assertTrue(transfer.discarded.isEmpty()) // the commit cleans up after itself
    }

    // #110: the counts, refusals and fallbacks below come from string resources.

    @Test fun confirmCountsEachPlural() {
        assertEquals("Replace everything with: 1 entry, 2 people, 1 tracker?", ImportPreview(1, 2, 1).question.english())
        assertEquals("Replace everything with: 3 entries, 1 person, 0 trackers?", ImportPreview(3, 1, 0).question.english())
    }

    @Test fun newerFormatNamesItsVersion() {
        transfer.prepareResult = DataResult.Error(BackupFormatException(BackupProblem.NEWER_VERSION, version = 4))
        pick()
        assertEquals(
            "This export was made by a newer version of Lattice (format 4). Update Lattice to import it. Nothing was changed.",
            await { vm.state.first { !it.busy && it.message != null } }.message.english(),
        )
    }

    @Test fun damagedFileShowsItsDetail() {
        transfer.prepareResult = DataResult.Error(BackupFormatException(BackupProblem.DAMAGED, "entry 3 names a missing tracker"))
        pick()
        assertEquals(
            "This Lattice export is incomplete or damaged: entry 3 names a missing tracker. Nothing was changed.",
            await { vm.state.first { !it.busy && it.message != null } }.message.english(),
        )
    }

    @Test fun exportFailureWithNoMessageSaysUnknownError() {
        transfer.exportResult = DataResult.Error(java.io.IOException())
        vm.export { block -> block(nullSink()) }
        assertEquals("Export failed: unknown error. Nothing was written.", await { vm.state.first { !it.busy && it.message != null } }.message.english())
    }

    @Test fun commitFailureWithNoMessageSaysDatabaseError() {
        transfer.prepareResult = DataResult.Success(prepared())
        transfer.commitResult = DataResult.Error(IllegalStateException())
        pick()
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        assertEquals("Import failed: database error. Nothing was changed.", await { vm.state.first { !it.busy && it.message != null } }.message.english())
    }

    @Test fun tooLargeExportSaysWhy() {
        transfer.exportResult = DataResult.Error(BackupTooLargeException(BackupPart.JSON))
        vm.export { block -> block(nullSink()) }
        assertEquals(
            "Export failed: This backup's journal data is too large to restore (over 64 MB). Nothing was written.",
            await { vm.state.first { !it.busy && it.message != null } }.message.english(),
        )
    }

    @Test fun pendingSwapIsWordedThroughItsWrapper() {
        transfer.prepareResult = DataResult.Success(prepared())
        transfer.commitResult = DataResult.Error(AppError.Unexpected(BackupFormatException(BackupProblem.SWAP_PENDING)))
        pick()
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        assertEquals(
            "Import failed: Photos from an earlier import are still being put in place. Restart Lattice and try again. Nothing was changed.",
            await { vm.state.first { !it.busy && it.message != null } }.message.english(),
        )
    }
    private fun outcome(): Pair<DataCard, StatusKind> =
        await { vm.state.first { !it.busy && it.message != null } }.message!!.let { it.card to it.kind }

    /** #171: each result shows in the card it came from, with its status. */
    @Test fun eachResultBelongsToItsCard() {
        vm.export { block -> block(nullSink()) }
        assertEquals(DataCard.Export to StatusKind.Good, outcome())
        transfer.exportResult = DataResult.Success(ExportReport(photosLeftOut = 2))
        vm.export { block -> block(nullSink()) }
        assertEquals(DataCard.Export to StatusKind.Attention, outcome())
        transfer.exportResult = DataResult.Error(java.io.IOException("disk full"))
        vm.export { block -> block(nullSink()) }
        assertEquals(DataCard.Export to StatusKind.Problem, outcome())

        transfer.prepareResult = DataResult.Error(BackupFormatException(BackupProblem.NOT_LATTICE))
        pick()
        assertEquals(DataCard.Import to StatusKind.Problem, outcome())
        vm.importFrom { throw java.io.IOException("gone") }
        assertEquals(DataCard.Import to StatusKind.Problem, outcome())
        transfer.prepareResult = DataResult.Success(prepared())
        transfer.commitResult = DataResult.Error(IllegalStateException("database error"))
        pick()
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        assertEquals(DataCard.Import to StatusKind.Problem, outcome())
    }

    // --- encryption (#195) ---

    private val locked = DataResult.Error(BackupFormatException(BackupProblem.LOCKED))
    private fun wrong(problem: BackupProblem) = DataResult.Error(BackupFormatException(problem))

    private fun pickEncrypted() {
        transfer.prepareResult = locked
        pick()
        await { vm.state.first { it.unlock != null } }
    }

    private fun tryWith(secret: String, result: DataResult<PreparedImport>) {
        transfer.prepareResult = result
        vm.onUnlockSecret(secret)
        vm.unlock()
        await { vm.state.first { !it.busy } }
    }

    @Test fun anEncryptedBackupAsksAndThenGoesOnAsUsual() {
        pickEncrypted()
        assertNull(vm.state.value.message) // being encrypted is no error
        tryWith("not it", wrong(BackupProblem.WRONG_SECRET))
        assertEquals(
            "That doesn't open this backup. If you changed your password since it was made, try the old one, or the recovery code.",
            vm.state.value.unlock?.problem.english(),
        )
        assertEquals("not it", vm.state.value.unlock?.secret) // to put right, not to type again
        tryWith("right", DataResult.Success(prepared()))
        assertNull(vm.state.value.unlock)
        assertNotNull(vm.state.value.pendingImport)
        assertEquals(listOf(null, "not it", "right"), transfer.secrets)
        assertEquals(2, photosFreed)
        assertTrue(transfer.committed.isEmpty())
    }

    @Test fun aDamagedEncryptedBackupSaysThatInstead() {
        pickEncrypted()
        tryWith("right", wrong(BackupProblem.DAMAGED_ZIP))
        val said = vm.state.value.unlock?.problem.english().orEmpty()
        assertTrue("password" !in said && said.endsWith("Nothing was changed."), said)
    }

    @Test fun leavingThePasswordPageForgetsTheFile() {
        pickEncrypted()
        vm.onUnlockSecret("typed")
        vm.cancelUnlock()
        assertNull(vm.state.value.unlock)
        vm.unlock()
        assertEquals(listOf<String?>(null), transfer.secrets)
    }

    @Test fun leavingWhileItOpensStopsItAndLeavesNothing() {
        val p = prepared()
        var opened = 0
        transfer.prepareResult = locked
        vm.importFrom { block ->
            block(BackupSource { -1 })
            // The second time the photos are staged, and the file is still being closed.
            if (++opened == 2) CompletableDeferred<Unit>().await()
        }
        await { vm.state.first { it.unlock != null } }
        transfer.prepareResult = DataResult.Success(p)
        vm.onUnlockSecret("right")
        vm.unlock()
        assertTrue(vm.state.value.busy)
        vm.cancelUnlock()
        assertEquals(listOf(p), transfer.discarded)
        with(vm.state.value) { assertTrue(!busy && unlock == null && pendingImport == null && message == null) }
    }

    private fun withPhone(phone: FakePhoneBackup) {
        vm = DataViewModel(transfer, journal, personPhotos, clock, PhotoRecoveryStatus { false }, encryption, { photosFreed++ }, phone)
    }

    /** The one that came from another phone waits until a journal is in: its own, or another file's. */
    @Test fun aFailedRestoreAnswersNothing() {
        val phone = FakePhoneBackup(PhoneBackupState(arrived = PhoneCopy(null, photos = true), asks = true))
        withPhone(phone)
        transfer.prepareResult = locked
        vm.openArrived()
        await { vm.state.first { it.unlock != null } }
        tryWith("right", DataResult.Success(prepared()))
        assertEquals(listOf("read", "read"), phone.calls)
        transfer.commitResult = DataResult.Error(IllegalStateException("database error"))
        vm.confirmImport()
        await { vm.state.first { !it.busy } }
        assertEquals(listOf("read", "read"), phone.calls)

        // Another file, picked by hand: not that one.
        transfer.commitResult = DataResult.Success(Unit)
        transfer.prepareResult = DataResult.Success(prepared())
        pick()
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        await { vm.state.first { it.imported } }
        assertEquals(listOf("read", "read", "decline"), phone.calls)
    }

    /** Today is Dec 4 on this clock. */
    @Test fun aCopyForAndroidThatIsNoLongerMadeIsNoticed() {
        val phone = FakePhoneBackup()
        withPhone(phone)
        val stopped = { vm.state.value.phoneStopped }
        encryption.state.value = EncryptionState.On(clock.now() - 10.days, clock.now())
        assertFalse(stopped()) // not read yet
        phone.state.value = PhoneBackupState()
        assertTrue(stopped()) // never made one
        phone.state.value = PhoneBackupState(made = PhoneCopy(LocalDate(2026, 12, 1), photos = true))
        assertFalse(stopped())
        phone.state.value = PhoneBackupState(made = PhoneCopy(LocalDate(2026, 11, 30), photos = true))
        assertTrue(stopped())
        encryption.state.value = EncryptionState.Off
        assertFalse(stopped())
        encryption.state.value = EncryptionState.On(clock.now(), clock.now())
        phone.state.value = PhoneBackupState()
        assertFalse(stopped()) // just turned on
        encryption.state.value = EncryptionState.On(clock.now() - 10.days, clock.now())
        phone.state.value = PhoneBackupState(arrived = PhoneCopy(LocalDate(2026, 11, 1), photos = true), asks = true)
        assertFalse(stopped()) // one waits for an answer: none is meant to be made
    }

    @Test fun restoringWhatArrivedSaysSo() {
        val phone = FakePhoneBackup(PhoneBackupState(arrived = PhoneCopy(null, photos = true), asks = true))
        withPhone(phone)
        assertNull(vm.state.value.phoneDay)
        phone.state.value = PhoneBackupState(arrived = PhoneCopy(LocalDate(2026, 12, 1), photos = true), asks = true)
        assertEquals("Dec 1", vm.state.value.phoneDay)
        transfer.prepareResult = DataResult.Success(prepared())
        vm.openArrived()
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        await { vm.state.first { it.imported } }
        assertEquals(listOf("read", "restored"), phone.calls)
    }

    @Test fun aRestoreSaysWhenItTurnedEncryptionOn() {
        val locks = BackupLocks("public", ByteArray(1), ByteArray(1))
        val with = { p: PreparedImport -> PreparedImport(p.document, p.photoCount, p.stagingName, locks) }
        // This phone had none: the transfer takes the backup's over while it commits.
        transfer.prepareResult = DataResult.Success(with(prepared()))
        pick()
        await { vm.state.first { it.pendingImport != null } }
        val gate = CompletableDeferred<Unit>().also { transfer.commitGate = it }
        vm.confirmImport()
        encryption.state.value = EncryptionState.On(clock.now(), clock.now())
        gate.complete(Unit)
        assertTrue(await { vm.state.first { it.imported } }.importTurnedEncryptionOn)
    }

    @Test fun aPhoneThatKeepsItsOwnEncryptionSaysNothing() {
        encryption.state.value = EncryptionState.On(clock.now(), clock.now())
        val p = prepared()
        transfer.prepareResult = DataResult.Success(PreparedImport(p.document, p.photoCount, p.stagingName, BackupLocks("public", ByteArray(1), ByteArray(1))))
        pick()
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        assertFalse(await { vm.state.first { it.imported } }.importTurnedEncryptionOn)
    }

    @Test fun theChosenFormIsWhatIsExported() {
        for (form in ExportForm.entries) {
            vm.export(vm.newExport(form)) { block -> block(nullSink()) }
            await { vm.state.first { !it.busy } }
        }
        assertEquals(ExportForm.entries.toList(), transfer.exportedForms)
    }

    /** Turned off while the place was being picked: a readable file named "encrypted" must not be left (CodeRabbit on #218). */
    @Test fun anExportThatIsNotWhatItsNameSaysFails() {
        encryption.state.value = EncryptionState.On(clock.now(), clock.now())
        val export = vm.newExport(ExportForm.AS_SET)
        encryption.state.value = EncryptionState.Off
        var kept = true
        vm.export(export) { block ->
            try {
                block(nullSink())
            } catch (e: Exception) {
                kept = false // DocumentIo deletes the file
                throw e
            }
        }
        assertFalse(kept)
        assertEquals(
            "Export failed: encryption was turned on or off meanwhile, try again. Nothing was written.",
            await { vm.state.first { it.message != null } }.message.english(),
        )
    }

    // --- sharing ---

    /** Never a readable file into another app: not when encryption is off, nor when it was turned off meanwhile. */
    @Test fun onlyAnEncryptedBackupIsShared() {
        val shared = mutableListOf<String>()
        val share: ShareFile = { name, write ->
            write(nullSink())
            shared += name
        }
        vm.shareBackup(share)
        assertEquals(0, transfer.exports)

        encryption.state.value = EncryptionState.On(clock.now(), clock.now())
        vm.shareBackup(share) // the fake's export comes out readable
        assertEquals(emptyList(), shared)
        assertEquals(
            "Couldn't make a backup to share: encryption was turned on or off meanwhile, try again.",
            vm.state.value.message.english(),
        )
        assertEquals(DataCard.Encryption, vm.state.value.message?.card)

        transfer.exportResult = DataResult.Success(ExportReport(photosLeftOut = 0, encrypted = true))
        vm.shareBackup(share)
        assertEquals(listOf("lattice-export-2026-12-04-encrypted.zip"), shared)
        assertNull(vm.state.value.message)
        assertEquals(listOf(ExportForm.AS_SET, ExportForm.AS_SET), transfer.exportedForms)

        transfer.exportResult = DataResult.Success(ExportReport(photosLeftOut = 2, encrypted = true))
        vm.shareBackup(share)
        assertEquals("2 photos couldn't be included", vm.state.value.message.english())
        assertFalse(vm.state.value.busy)
    }

    @Test fun anExportThatCantBeEncryptedSaysWhy() {
        transfer.exportResult = DataResult.Error(EncryptionUnreadableException())
        vm.export { block -> block(nullSink()) }
        assertEquals(
            "Export failed: Lattice can't read its encryption settings, set encryption up again. Nothing was written.",
            await { vm.state.first { it.message != null } }.message.english(),
        )
    }

    @Test fun theCardFollowsTheSettingAndTheTime() {
        assertEquals(EncryptionCard.Off, vm.state.value.encryption)
        encryption.state.value = EncryptionState.Unreadable
        assertEquals(EncryptionCard.Unreadable, vm.state.value.encryption)
        encryption.state.value = EncryptionState.On(clock.now() - 400.days, clock.now() - 180.days)
        assertEquals(EncryptionCard.On("Oct 30, 2025", "Jun 7", overdue = false), vm.state.value.encryption)
        encryption.state.value = EncryptionState.On(clock.now(), clock.now() - 181.days)
        assertEquals(true, (vm.state.value.encryption as EncryptionCard.On).overdue)
    }

    @Test fun turningOffReportsWhatCameOfIt() {
        encryption.state.value = EncryptionState.On(clock.now(), clock.now())
        encryption.failure = java.io.IOException("read-only")
        vm.turnOffEncryption()
        assertEquals("Couldn't turn encryption off: read-only. Nothing was changed.", vm.state.value.message.english())
        encryption.failure = null
        vm.turnOffEncryption()
        assertEquals(EncryptionCard.Off, vm.state.value.encryption)
        assertEquals("New backups won't be encrypted.", vm.state.value.message.english())
        assertEquals(DataCard.Encryption, vm.state.value.message?.card)
    }

    /** #171: the progress bar sits in the card whose action runs. */
    @Test fun theWorkingCardFollowsTheAction() {
        val written = CompletableDeferred<Unit>()
        vm.export { block ->
            written.await()
            block(nullSink())
        }
        assertEquals(DataCard.Export, vm.state.value.working)
        assertTrue(vm.state.value.busy)
        written.complete(Unit)
        assertNull(await { vm.state.first { !it.busy } }.working)

        val read = CompletableDeferred<Unit>()
        vm.importFrom { block ->
            read.await()
            block(BackupSource { -1 })
        }
        assertEquals(DataCard.Import, vm.state.value.working)
        transfer.prepareResult = DataResult.Success(prepared())
        read.complete(Unit)
        assertNull(await { vm.state.first { it.pendingImport != null } }.working)

        val gate = CompletableDeferred<Unit>()
        transfer.commitGate = gate
        vm.confirmImport()
        assertEquals(DataCard.Import, vm.state.value.working)
        gate.complete(Unit)
        assertNull(await { vm.state.first { it.imported } }.working)
    }
}
