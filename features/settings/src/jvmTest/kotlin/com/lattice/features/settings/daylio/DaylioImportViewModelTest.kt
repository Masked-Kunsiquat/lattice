package com.lattice.features.settings.daylio

import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.daylio.ActivityChoice
import com.lattice.core.data.daylio.CreateFile
import com.lattice.core.data.daylio.DaylioImporter
import com.lattice.core.data.daylio.DaylioProblem
import com.lattice.core.data.daylio.JavaZipWalker
import com.lattice.core.data.daylio.OpenFile
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.InputProblem
import com.lattice.features.settings.english
import com.lattice.features.settings.text.text
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout

/** Invented Daylio data only. */
class DaylioImportViewModelTest {
    private val clock = FixedAppClock(Instant.parse("2026-12-12T12:00:00Z"))
    private lateinit var db: LatticeDatabase
    private lateinit var trackers: TrackerRepository
    private lateinit var importer: DaylioImporter
    private lateinit var vm: DaylioImportViewModel

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(12)
    private val m4a = byteArrayOf(0, 0, 0, 0x18) + "ftypM4A ".encodeToByteArray() + ByteArray(4)

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        val store = InMemoryPhotoStore()
        trackers = TrackerRepository(db)
        importer = DaylioImporter(db, JournalRepository(db, clock, store), store, clock)
        vm = DaylioImportViewModel(importer, trackers, JavaZipWalker())
    }

    @AfterTest fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun backupZip(withOther: Boolean = false, json: String? = null): ByteArray {
        val otherAsset = if (withOther) ",{\"id\":2,\"checksum\":\"${"b".repeat(32)}\",\"type\":2}" else ""
        val doc = json ?: """
            {"dayEntries":[
               {"id":1,"datetime":1650000000000,"timeZoneOffset":0,"year":2022,"month":3,"day":15,"hour":5,"minute":20,
                "mood":1,"tags":[10,11,12],"assets":[1${if (withOther) ",2" else ""}]}],
             "customMoods":[{"id":1,"mood_group_id":1}],
             "tags":[{"id":10,"name":"park","id_tag_group":1,"order":1,"state":0},
                     {"id":11,"name":"bench","id_tag_group":1,"order":2,"state":0},
                     {"id":12,"name":"6-8 hours","id_tag_group":2,"order":1,"state":0}],
             "tag_groups":[{"id":1,"name":"Spots","order":1},{"id":2,"name":"Rest","order":2}],
             "assets":[{"id":1,"checksum":"${"a".repeat(32)}","type":1}$otherAsset]}
        """.trimIndent()
        return ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("backup.daylio"))
                z.write(doc.encodeToByteArray())
                z.closeEntry()
                z.putNextEntry(ZipEntry("assets/photos/2022/4/${"a".repeat(32)}"))
                z.write(jpeg)
                z.closeEntry()
                if (withOther) {
                    z.putNextEntry(ZipEntry("assets/audio/2022/4/${"b".repeat(32)}"))
                    z.write(m4a)
                    z.closeEntry()
                }
                Unit
            }
        }.toByteArray()
    }

    private fun opener(bytes: ByteArray): OpenFile = { block ->
        var pos = 0
        block(
            BackupSource { buffer ->
                if (pos >= bytes.size) {
                    -1
                } else {
                    minOf(buffer.size, bytes.size - pos).also { n ->
                        bytes.copyInto(buffer, 0, pos, pos + n)
                        pos += n
                    }
                }
            },
        )
    }

    private fun mapping(): DaylioImportState.Mapping = await { vm.state.first { it is DaylioImportState.Mapping } } as DaylioImportState.Mapping

    @Test fun availableOnlyWithAZipWalker() {
        assertTrue(vm.available)
        assertFalse(DaylioImportViewModel(importer, trackers, null).available)
    }

    @Test fun pickReadsThenMaps() {
        vm.onFilePicked(opener(backupZip()))
        val m = mapping()
        assertEquals(1, m.summary.entries)
        assertEquals(1, m.summary.photos)
        assertEquals(listOf(10L, 11L, 12L), m.rows.map { it.tagId })
        assertTrue(m.sleepAvailable)
        assertEquals(ActivityChoice.SleepHours(7.0), m.rows.last().choice)
    }

    @Test fun formatErrorShowsMessage() {
        vm.onFilePicked(opener("not a zip".encodeToByteArray()))
        val s = await { vm.state.first { it is DaylioImportState.Failed } } as DaylioImportState.Failed
        assertEquals("This file isn't a Daylio backup.", s.message.english())
    }

    @Test fun duplicateShowsMessage() {
        vm.onFilePicked(opener(backupZip()))
        mapping()
        vm.startImport()
        await { vm.state.first { it is DaylioImportState.Done } }
        val again = DaylioImportViewModel(importer, trackers, JavaZipWalker())
        again.onFilePicked(opener(backupZip()))
        val s = await { again.state.first { it is DaylioImportState.Failed } } as DaylioImportState.Failed
        assertEquals("This Daylio backup is already in your journal.", s.message.english())
    }

    private suspend fun sleepId(): Long = trackers.all().first().single { it.tag == "sleep" }.id

    @Test fun anImportErrorKeepsTheMappingWithABanner() {
        vm.onFilePicked(opener(backupZip()))
        val before = mapping()
        vm.setChoice(10, ActivityChoice.Place)
        // The Sleep tracker goes away after the mapping was made: the import refuses, nothing is written.
        await { trackers.setArchived(sleepId(), true) }
        vm.startImport()
        val m = await { vm.state.first { it is DaylioImportState.Mapping && it.error != null } } as DaylioImportState.Mapping
        assertTrue(m.error.english()!!.startsWith("The Sleep tracker is missing"))
        // The rows and the owner's choices are still there to change and try again.
        assertEquals(before.rows.map { it.tagId }, m.rows.map { it.tagId })
        assertEquals(ActivityChoice.Place, m.rows.single { it.tagId == 10L }.choice)
        // Choosing again clears the banner.
        vm.setChoice(12, ActivityChoice.Skip)
        assertEquals(null, (vm.state.value as DaylioImportState.Mapping).error)
        vm.startImport()
        await { vm.state.first { it is DaylioImportState.Done } }
    }

    @Test fun aFileErrorAtImportGoesBackToTheStartAndResets() {
        vm.onFilePicked(opener(backupZip()))
        mapping()
        // Another screen imports the same backup meanwhile: this one is refused as a duplicate.
        val other = DaylioImportViewModel(importer, trackers, JavaZipWalker())
        other.onFilePicked(opener(backupZip()))
        await { other.state.first { it is DaylioImportState.Mapping } }
        other.startImport()
        await { other.state.first { it is DaylioImportState.Done } }
        vm.startImport()
        val failed = await { vm.state.first { it is DaylioImportState.Failed } } as DaylioImportState.Failed
        assertEquals("This Daylio backup is already in your journal.", failed.message.english())
        vm.reset()
        assertEquals(DaylioImportState.Idle, vm.state.value)
    }

    @Test fun aFileThatCantBeReadSaysSo() {
        vm.onFilePicked { _ -> throw java.io.IOException("the provider went away") }
        val s = await { vm.state.first { it is DaylioImportState.Failed } } as DaylioImportState.Failed
        assertEquals("Couldn't read this file. Try again.", s.message.english())
    }

    @Test fun aPickWhileImportingIsIgnored() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val bytes = backupZip()
        var opens = 0
        val slow: OpenFile = { block ->
            // The import opens the file a second time to read its photos: hold it there.
            if (++opens == 2) gate.await()
            opener(bytes)(block)
        }
        vm.onFilePicked(slow)
        mapping()
        vm.startImport()
        await { vm.state.first { it is DaylioImportState.Importing } }
        vm.onFilePicked(opener("not a zip".encodeToByteArray()))
        assertTrue(vm.state.value is DaylioImportState.Importing)
        gate.complete(Unit)
        await { vm.state.first { it is DaylioImportState.Done } }
    }

    @Test fun sleepHoursAreNotOfferedWithoutTheSleepTracker() {
        await { trackers.setArchived(sleepId(), true) }
        vm.onFilePicked(opener(backupZip()))
        val m = mapping()
        assertFalse(m.sleepAvailable)
        assertEquals(ActivityChoice.NewTracker, m.rows.single { it.tagId == 12L }.choice)
        vm.setChoice(12, ActivityChoice.SleepHours(7.0))
        assertEquals(ActivityChoice.NewTracker, (vm.state.value as DaylioImportState.Mapping).rows.single { it.tagId == 12L }.choice)
    }

    @Test fun afterThePhotosTheProgressSaysEntries() {
        assertEquals(false, DaylioImportState.Importing(1, 3).addingEntries)
        assertEquals(true, DaylioImportState.Importing(3, 3).addingEntries)
        // No photos at all: straight to the entries.
        assertEquals(true, DaylioImportState.Importing(0, 0).addingEntries)
    }

    @Test fun savingAttachmentsHasItsOwnStep() {
        vm.onFilePicked(opener(backupZip(withOther = true)))
        mapping()
        vm.startImport()
        await { vm.state.first { it is DaylioImportState.Attachments } }
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val create: CreateFile = { _, _, write ->
            gate.await()
            write(BackupSink { _, _, _ -> })
        }
        vm.saveAttachments(create)
        assertEquals(DaylioImportState.SavingAttachments, vm.state.value)
        gate.complete(Unit)
        await { vm.state.first { it is DaylioImportState.Done } }
    }

    @Test fun setGroupChangesEveryRowInGroup() {
        vm.onFilePicked(opener(backupZip()))
        mapping()
        vm.setGroup(1, ActivityChoice.Place)
        val rows = mapping().rows
        assertEquals(listOf(ActivityChoice.Place, ActivityChoice.Place), rows.filter { it.groupId == 1L }.map { it.choice })
        assertEquals(ActivityChoice.SleepHours(7.0), rows.single { it.groupId == 2L }.choice)
    }

    @Test fun sleepHoursOnlyForMatchingRowsWhenAvailable() {
        vm.onFilePicked(opener(backupZip()))
        mapping()
        vm.setChoice(10, ActivityChoice.SleepHours(7.0))
        assertEquals(ActivityChoice.NewTracker, mapping().rows.single { it.tagId == 10L }.choice)
        vm.setChoice(12, ActivityChoice.Skip)
        vm.setGroup(2, ActivityChoice.SleepHours(0.0))
        // A group set to sleep hours gives each row its own range's hours.
        assertEquals(ActivityChoice.SleepHours(7.0), mapping().rows.single { it.tagId == 12L }.choice)
    }

    @Test fun importWithOthersGoesToAttachmentsElseDone() {
        vm.onFilePicked(opener(backupZip(withOther = true)))
        mapping()
        vm.startImport()
        val a = await { vm.state.first { it is DaylioImportState.Attachments } } as DaylioImportState.Attachments
        assertEquals(1, a.count)
        assertEquals(1, a.report.entries)
        val saved = mutableMapOf<String, Int>()
        val create: CreateFile = { name, _, write ->
            var n = 0
            write(BackupSink { _, _, len -> n += len })
            saved[name] = n
        }
        vm.saveAttachments(create)
        val done = await { vm.state.first { it is DaylioImportState.Done } } as DaylioImportState.Done
        assertEquals(setOf("daylio-2022-04-15-1.m4a"), saved.keys)
        assertEquals("Imported 1 entry.", done.message.english())
        assertEquals("1 other attachment saved.", done.attachmentsMessage.english())
    }

    @Test fun importWithoutOthersGoesStraightToDone() {
        vm.onFilePicked(opener(backupZip()))
        mapping()
        vm.startImport()
        val done = await { vm.state.first { it is DaylioImportState.Done } } as DaylioImportState.Done
        assertEquals(1, done.report.entries)
        assertEquals(null, done.attachmentsMessage.english())
    }

    @Test fun skipAttachmentsGoesToDone() {
        vm.onFilePicked(opener(backupZip(withOther = true)))
        mapping()
        vm.startImport()
        await { vm.state.first { it is DaylioImportState.Attachments } }
        vm.skipAttachments()
        val done = await { vm.state.first { it is DaylioImportState.Done } } as DaylioImportState.Done
        assertEquals(null, done.attachmentsMessage.english())
    }

    @Test fun doneMessageCountsLeftOutPhotos() {
        assertEquals("Imported 52 entries. 2 photos couldn't be included.", doneMessage(com.lattice.core.data.daylio.DaylioImportReport(52, 2)).english())
        assertEquals("Imported 1 entry. 1 photo couldn't be included.", doneMessage(com.lattice.core.data.daylio.DaylioImportReport(1, 1)).english())
    }

    @Test fun confirmQuestionMentionsOthersOnlyWhenThere() {
        assertEquals("Add 52 entries and 9 photos from Daylio?", confirmQuestion(com.lattice.core.data.daylio.DaylioSummary(52, 9, 0)).english())
        assertEquals(
            "Add 52 entries and 9 photos from Daylio? 2 other attachments can be saved to a folder afterwards.",
            confirmQuestion(com.lattice.core.data.daylio.DaylioSummary(52, 9, 2)).english(),
        )
    }

    @Test fun attachmentSaveFailureDoesNotSayNothingWasAdded() {
        vm.onFilePicked(opener(backupZip(withOther = true)))
        mapping()
        vm.startImport()
        await { vm.state.first { it is DaylioImportState.Attachments } }
        val failing: CreateFile = { _, _, _ -> throw java.io.IOException("the file could not be created") }
        vm.saveAttachments(failing)
        val done = await { vm.state.first { it is DaylioImportState.Done } } as DaylioImportState.Done
        assertEquals("Imported 1 entry.", done.message.english())
        assertEquals("The other attachments couldn't be saved.", done.attachmentsMessage.english())
    }

    @Test fun theBackupIsReadOffTheMainThread() {
        var thread = ""
        val open = opener(backupZip())
        vm.onFilePicked { block ->
            thread = Thread.currentThread().name
            open(block)
        }
        mapping()
        assertTrue(thread.contains("DefaultDispatcher"), "read on $thread")
    }

    /** Feature review on #184: a duplicate caught only at import still offers the other attachments. */
    @Test fun aDuplicateCaughtAtImportOffersTheOtherAttachments() {
        vm.onFilePicked(opener(backupZip(withOther = true)))
        val m = mapping()
        assertEquals(1, m.summary.others)
        assertEquals(1, (importFailed(m, AppError.ValidationError.DaylioRefused(DaylioProblem.ALREADY_IMPORTED)) as DaylioImportState.Failed).others)
        assertEquals(0, (importFailed(m, AppError.ValidationError.DaylioRefused(DaylioProblem.DAMAGED)) as DaylioImportState.Failed).others)
    }

    /** Feature review on #184: with no reset before the picker, a refused file is replaced by the next one picked. */
    @Test fun aFilePickedAfterARefusalIsRead() {
        val again = pickedAgain(backupZip(withOther = true))
        assertEquals(1, failed(again).others)
        // The same entries without the attachment: refused again, but now as this file, with nothing to save.
        again.onFilePicked(opener(backupZip()))
        val next = await { again.state.first { it is DaylioImportState.Failed && it.others == 0 } } as DaylioImportState.Failed
        assertEquals("This Daylio backup is already in your journal.", next.message.english())
    }

    /** #110: the screen goes back to choosing a file for a problem with the file itself, and keeps the mapping otherwise. */
    @Test fun fileProblemsReturnToPicking() {
        vm.onFilePicked(opener(backupZip()))
        val m = mapping()
        for (problem in DaylioProblem.entries) {
            val next = importFailed(m, AppError.ValidationError.DaylioRefused(problem))
            if (problem.aboutTheFile) {
                assertEquals(problem.text().english(), (next as DaylioImportState.Failed).message.english(), problem.name)
            } else {
                assertEquals(problem.text(), (next as DaylioImportState.Mapping).error, problem.name)
            }
        }
        // #118: a refusal that comes back wrapped is still about the file.
        val wrapped = importFailed(m, AppError.DatabaseError.QueryError(AppError.ValidationError.DaylioRefused(DaylioProblem.DAMAGED)))
        assertEquals(DaylioProblem.DAMAGED.text().english(), (wrapped as DaylioImportState.Failed).message.english())
        // A store refusal mid-import reads as its sentence, never its code name.
        assertEquals(
            "This photo can't be added right now.",
            (importFailed(m, AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD_NOW)) as DaylioImportState.Mapping).error.english(),
        )
        // Anything else keeps the mapping with the generic banner.
        assertEquals(
            "The import didn't finish. Try again.",
            (importFailed(m, IllegalStateException("disk")) as DaylioImportState.Mapping).error.english(),
        )
    }

    private fun failed(model: DaylioImportViewModel = vm): DaylioImportState.Failed =
        await { model.state.first { it is DaylioImportState.Failed } } as DaylioImportState.Failed

    /** Imports [bytes] once, then returns a fresh screen's view model that picked them again. */
    private fun pickedAgain(bytes: ByteArray): DaylioImportViewModel {
        vm.onFilePicked(opener(bytes))
        mapping()
        vm.startImport()
        await { vm.state.first { it is DaylioImportState.Attachments || it is DaylioImportState.Done } }
        if (vm.state.value is DaylioImportState.Attachments) vm.skipAttachments()
        return DaylioImportViewModel(importer, trackers, JavaZipWalker()).also { it.onFilePicked(opener(bytes)) }
    }

    private suspend fun entryCount(): Int = JournalRepository(db, clock, InMemoryPhotoStore()).timeline().first().size

    /** #102: a backup already in the journal can still save its other attachments, writing nothing else. */
    @Test fun aRefusedDuplicateOffersItsOtherAttachments() {
        val again = pickedAgain(backupZip(withOther = true))
        val refused = failed(again)
        assertEquals("This Daylio backup is already in your journal.", refused.message.english())
        assertEquals(1, refused.others)
        assertFalse(refused.holdsBack)
        val before = await { entryCount() }

        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val saved = mutableMapOf<String, Int>()
        val create: CreateFile = { name, _, write ->
            gate.await()
            var n = 0
            write(BackupSink { _, _, len -> n += len })
            saved[name] = n
        }
        again.saveRefusedAttachments("folder", create)
        val saving = again.state.value as DaylioImportState.Failed
        assertTrue(saving.savingOthers)
        assertTrue(saving.holdsBack)
        // Nothing else may start meanwhile.
        again.reset()
        again.onFilePicked(opener(backupZip()))
        assertTrue((again.state.value as DaylioImportState.Failed).savingOthers)

        gate.complete(Unit)
        val done = await { again.state.first { it is DaylioImportState.Failed && !it.savingOthers } } as DaylioImportState.Failed
        assertEquals(OthersResult(done.othersResult!!.text, saved = true), done.othersResult)
        assertEquals("1 other attachment saved.", done.othersResult.text.english())
        assertEquals(setOf("daylio-2022-04-15-1.m4a"), saved.keys)
        assertEquals("This Daylio backup is already in your journal.", done.message.english())
        assertFalse(done.holdsBack)
        assertEquals(before, await { entryCount() })
    }

    @Test fun aRefusedDuplicateWithoutOthersOffersNothing() {
        val refused = failed(pickedAgain(backupZip()))
        assertEquals("This Daylio backup is already in your journal.", refused.message.english())
        assertEquals(0, refused.others)
    }

    /** #186: saving again into the same folder writes nothing twice; another folder gets everything. */
    @Test fun savingAgainSkipsWhatThatFolderHas() {
        val again = pickedAgain(backupZip(withOther = true))
        failed(again)
        val written = mutableListOf<String>()
        fun save(folder: String) {
            again.saveRefusedAttachments(folder) { name, _, write ->
                write(BackupSink { _, _, _ -> })
                written += "$folder/$name"
            }
            val done = await { again.state.first { it is DaylioImportState.Failed && !it.savingOthers && it.othersResult != null } } as DaylioImportState.Failed
            assertEquals("1 other attachment saved.", done.othersResult!!.text.english())
        }
        save("a")
        save("a")
        save("b")
        assertEquals(listOf("a/daylio-2022-04-15-1.m4a", "b/daylio-2022-04-15-1.m4a"), written)
    }

    @Test fun aFailedSaveFromARefusedFileSaysSo() {
        val again = pickedAgain(backupZip(withOther = true))
        failed(again)
        again.saveRefusedAttachments("folder") { _, _, _ -> throw java.io.IOException("the file could not be created") }
        val done = await { again.state.first { it is DaylioImportState.Failed && it.othersResult != null } } as DaylioImportState.Failed
        assertFalse(done.othersResult!!.saved)
        assertEquals("The other attachments couldn't be saved.", done.othersResult.text.english())
        assertEquals(1, done.others) // the button stays for another try
    }

    @Test fun otherRefusalsOfferNothing() {
        vm.onFilePicked(opener("not a zip".encodeToByteArray()))
        assertEquals(0, failed().others)
        // A refusal resets to the start, where nothing is held.
        vm.reset()
        assertEquals(DaylioImportState.Idle, vm.state.value)
    }

    @Test fun backIsHeldFromTheImportUntilTheRestart() {
        assertFalse(DaylioImportState.Idle.holdsBack)
        assertFalse(DaylioImportState.Reading.holdsBack)
        assertFalse(DaylioImportState.Failed(com.lattice.core.ui.text.UiText.Raw("x")).holdsBack)
        assertTrue(DaylioImportState.Importing(0, 1).holdsBack)
        assertTrue(DaylioImportState.SavingAttachments.holdsBack)
        assertTrue(DaylioImportState.Attachments(com.lattice.core.data.daylio.DaylioImportReport(1, 0), 1).holdsBack)
        assertTrue(DaylioImportState.Done(com.lattice.core.data.daylio.DaylioImportReport(1, 0)).holdsBack)
    }
}
