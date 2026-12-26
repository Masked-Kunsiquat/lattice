package com.lattice.core.data.backup

import com.lattice.core.data.backup.lock.BackupLock
import com.lattice.core.data.backup.lock.BackupLocks
import com.lattice.core.data.backup.lock.ExportLocks
import com.lattice.core.data.backup.lock.Unlocking
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.photos.PhotoCipher
import com.lattice.core.data.photos.PhotoFiles
import com.lattice.core.data.photos.PhotoSwap
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.photos.ProcessedPhoto
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

class ZipBackupTransferTest {
    private val root: File = Files.createTempDirectory("transfer-test").toFile()
    private val clock = FixedAppClock(Instant.parse("2026-12-06T12:00:00Z"))
    private val files = PhotoFiles(root, clock)
    private val cipher = PhotoCipher { ByteArray(32) { it.toByte() } }
    private val rows = FakeRows()
    private var renewCalls = 0
    private var readyCalls = 0

    /** Runs inside `awaitReady`: a test can hold an import there. */
    private var readyHook: suspend () -> Unit = {}

    private val A = "00000000-0000-0000-0000-00000000000a"
    private val B = "00000000-0000-0000-0000-00000000000b"
    private val C = "00000000-0000-0000-0000-00000000000c"

    /** The crops [processor] was asked for. */
    private val crops = mutableListOf<SquareCrop>()

    /** Returns its input as both encodings, at a fixed size (a square's shorter edge); refuses an empty source. */
    private val processor = object : com.lattice.core.data.photos.PhotoProcessor {
        override fun process(source: ByteArray) = if (source.isEmpty()) null else ProcessedPhoto(source, source, 640, 480)
        override fun processSquare(source: ByteArray, crop: SquareCrop): ProcessedPhoto {
            crops += crop
            return ProcessedPhoto(source, source, 480, 480)
        }
    }

    /** When true, moving a folder onto `photos/` fails (a rename the file system refuses). */
    private var blockPhotosMove = false

    /** Far after every file these tests write: no file counts as recently added (see PhotoSwapTest for that rule). */
    private val swapClock = FixedAppClock(Instant.parse("2100-01-01T00:00:00Z"))
    private val swap = PhotoSwap(root, swapClock, { rows.photoFileNames() }) { from, to ->
        if (blockPhotosMove && to.name == "photos") false else from.renameTo(to)
    }

    /** Cheap: the real cost is tested on a phone (BackupLockDeviceTest). */
    private val lock = BackupLock(workFactor = 4)
    private val password = "correct horse battery staple"
    private val code = "7K3M-9QXT-2VBH-WN5R-C8JD-P4GF"
    private val exportLocks = FakeExportLocks()

    private class FakeExportLocks : ExportLocks {
        var set: BackupLocks? = null
        var unreadable = false
        var refuses = false
        val adopted = mutableListOf<BackupLocks>()

        override suspend fun current(): BackupLocks? = if (unreadable) throw EncryptionUnreadableException() else set

        override suspend fun adopt(locks: BackupLocks): suspend () -> Unit {
            if (refuses) throw java.io.IOException("disk full")
            adopted += locks
            return { adopted -= locks }
        }
    }

    private fun transfer(
        zipCap: Long = ZipBackupTransfer.MAX_ZIP_BYTES,
        jsonCap: Long = ZipBackupTransfer.MAX_JSON_BYTES,
        imageCap: Long = ZipBackupTransfer.MAX_IMAGE_BYTES,
        processor: com.lattice.core.data.photos.PhotoProcessor = this.processor,
    ) = ZipBackupTransfer(
        rows = rows,
        files = files,
        cipher = cipher,
        processor = processor,
        renewKeyIfUnusable = { renewCalls++ },
        swap = swap,
        clock = clock,
        awaitReady = {
            readyCalls++
            readyHook()
        },
        locks = exportLocks,
        lock = lock,
        zipCap = zipCap,
        jsonCap = jsonCap,
        imageCap = imageCap,
    )

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    // --- fixtures ---

    private class FakeRows : BackupRows {
        var doc: BackupDocument = document(emptyList())
        var failReplace = false

        /** The rows change, then an error is reported (an exception after the commit). */
        var applyThenFail = false

        /** Like BackupRepository.replaceAll: a built-in the file lacks is put back after the inserts. */
        var restoreBuiltIns = false
        override suspend fun snapshot() = doc
        override suspend fun replaceAll(doc: BackupDocument): DataResult<Unit> {
            if (failReplace) return DataResult.Error(AppError.DatabaseError.ConstraintViolation("no"))
            this.doc = if (restoreBuiltIns && doc.detailCategories.none { it.builtinKey == "notes" }) {
                doc.copy(
                    detailCategories = doc.detailCategories + DetailCategoryRow(900, "Notes", "notes", 0, false),
                    relationshipLabels = doc.relationshipLabels + RelationshipLabelRow(901, "Family", "family", 0),
                )
            } else {
                doc
            }
            if (applyThenFail) return DataResult.Error(AppError.DatabaseError.QueryError(IllegalStateException("after commit")))
            return DataResult.Success(Unit)
        }
        override suspend fun photoFileNames() = (doc.photos.map { it.fileName } + doc.personPhotos.map { it.fileName }).toSet()
    }

    private fun row(id: Long, name: String, w: Int = 10, h: Int = 10) =
        PhotoRow(id = id, entryId = 1, fileName = name, position = id.toInt(), width = w, height = h, addedAt = 5)

    private fun image(name: String) = "image-$name".encodeToByteArray()

    /** Stores [name] in `photos/` the way the app does. */
    private fun store(name: String) {
        val plain = image(name)
        files.write(files.dir, name, PhotoVariant.FULL, cipher.encrypt(plain, files.fileName(name, PhotoVariant.FULL)))
        files.write(files.dir, name, PhotoVariant.THUMB, cipher.encrypt(plain, files.fileName(name, PhotoVariant.THUMB)))
    }

    /** The file name the rows now give photo row [id]: an import stages every image under a fresh name. */
    private fun nameOf(id: Long): String = rows.doc.photos.single { it.id == id }.fileName

    private fun readStored(name: String): ByteArray? =
        files.readBlob(name, PhotoVariant.FULL)?.let { cipher.decrypt(it, files.fileName(name, PhotoVariant.FULL)) }

    private suspend fun exportBytes(t: ZipBackupTransfer = transfer()): Pair<ByteArray, ExportReport> {
        val out = ByteArrayOutputStream()
        val report = assertIs<DataResult.Success<ExportReport>>(t.export { b, o, l -> out.write(b, o, l) }).data
        return out.toByteArray() to report
    }

    private fun source(bytes: ByteArray): BackupSource {
        val input = ByteArrayInputStream(bytes)
        return BackupSource { buffer -> input.read(buffer) }
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, bytes) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(bytes)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun zipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                map[e.name] = z.readBytes()
            }
        }
        return map
    }

    private fun json(doc: BackupDocument) = BackupCodec.encode(doc)

    private fun assertRefused(result: DataResult<PreparedImport>) {
        val error = assertIs<DataResult.Error>(result)
        assertIs<BackupFormatException>(error.throwable)
        assertNoStaging()
    }

    private fun assertNoStaging() {
        val left = root.listFiles().orEmpty().filter { it.name.startsWith("photos-import-") }
        assertTrue(left.isEmpty(), "staging left behind: ${left.map { it.name }}")
    }

    private suspend fun importBytes(bytes: ByteArray, t: ZipBackupTransfer = transfer()) {
        val prepared = assertIs<DataResult.Success<PreparedImport>>(t.prepareImport(source(bytes))).data
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
    }

    // --- tests ---

    @Test
    fun exportThenImportRoundTripsRowsAndPhotos() = runTest {
        store(A)
        store(B)
        val original = document(listOf(row(1, A), row(2, B)))
        rows.doc = original
        val (bytes, report) = exportBytes()
        assertEquals(0, report.photosLeftOut)
        val entries = zipEntries(bytes)
        assertEquals(setOf("backup.json", "photos/$A.jpg", "photos/$B.jpg"), entries.keys)
        assertContentEquals(image(A), entries["photos/$A.jpg"])

        // A different journal on the same device is replaced by the export.
        files.delete(listOf(A, B))
        store(C)
        rows.doc = document(listOf(row(1, C)))

        importBytes(bytes)

        // Every image gets a fresh name; the rows follow it.
        val newA = nameOf(1)
        val newB = nameOf(2)
        assertTrue(newA !in setOf(A, B, C) && newB !in setOf(A, B, C) && newA != newB)
        assertEquals(
            original.photos.map { it.copy(fileName = nameOf(it.id), width = 640, height = 480) },
            rows.doc.photos,
        )
        assertEquals(original.entries, rows.doc.entries)
        assertContentEquals(image(A), readStored(newA))
        assertContentEquals(image(B), readStored(newB))
        val thumb = files.readBlob(newA, PhotoVariant.THUMB)
        assertNotNull(thumb)
        assertContentEquals(image(A), cipher.decrypt(thumb, files.fileName(newA, PhotoVariant.THUMB)))
        assertEquals(setOf("$newA.img", "$newA.thumb", "$newB.img", "$newB.thumb"), files.dir.list().orEmpty().toSet())
        assertFalse(File(root, "photos-swap").exists())
        assertFalse(File(root, "photos-old").exists())
        assertNoStaging()
        assertEquals(1, renewCalls)
    }

    @Test
    fun unreadablePhotosAreLeftOutAndCounted() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A), row(2, B))) // B has no file
        val (bytes, report) = exportBytes()
        assertEquals(1, report.photosLeftOut)
        val entries = zipEntries(bytes)
        val exported = BackupCodec.decode(entries.getValue("backup.json"))
        assertEquals(listOf(A), exported.photos.map { it.fileName })
        assertFalse("photos/$B.jpg" in entries)

        importBytes(bytes)
        assertEquals(1, rows.doc.photos.size)
        assertContentEquals(image(A), readStored(nameOf(1)))
    }

    private fun personRow(personId: Long, name: String) = PersonPhotoRow(personId, name, 10, 10)

    @Test
    fun peoplesPhotosTravelInTheZip() = runTest {
        store(A)
        store(B)
        val original = document(listOf(row(1, A)), listOf(personRow(1, B)))
        rows.doc = original
        val (bytes, report) = exportBytes()
        assertEquals(0, report.photosLeftOut)
        val entries = zipEntries(bytes)
        assertEquals(setOf("backup.json", "photos/$A.jpg", "photos/$B.jpg"), entries.keys)
        assertEquals(listOf(personRow(1, B)), BackupCodec.decode(entries.getValue("backup.json")).personPhotos)

        files.delete(listOf(A, B))
        rows.doc = document(emptyList())
        importBytes(bytes)

        val person = rows.doc.personPhotos.single()
        val entryPhoto = rows.doc.photos.single()
        assertEquals(1, person.personId)
        assertTrue(person.fileName !in setOf(A, B) && person.fileName != entryPhoto.fileName)
        assertContentEquals(image(B), readStored(person.fileName))
        assertContentEquals(image(A), readStored(entryPhoto.fileName))
        // Only a square is kept of a person's photo: the middle of one that isn't (CodeRabbit, #191).
        assertEquals(480 to 480, person.width to person.height)
        assertEquals(listOf(SquareCrop(0.125f, 0f, 1f)), crops)
        assertEquals(640 to 480, entryPhoto.width to entryPhoto.height)
        val thumb = assertNotNull(files.readBlob(person.fileName, PhotoVariant.THUMB))
        assertContentEquals(image(B), cipher.decrypt(thumb, files.fileName(person.fileName, PhotoVariant.THUMB)))
        assertEquals(
            setOf("${person.fileName}.img", "${person.fileName}.thumb", "${entryPhoto.fileName}.img", "${entryPhoto.fileName}.thumb"),
            files.dir.list().orEmpty().toSet(),
        )
        assertNoStaging()
    }

    @Test
    fun aSquarePersonPhotoIsNotCutAgain() = runTest {
        store(B)
        rows.doc = document(emptyList(), listOf(personRow(1, B)))
        val (bytes, _) = exportBytes()
        val square = com.lattice.core.data.photos.PhotoProcessor { src -> ProcessedPhoto(src, src, 1024, 1024) }
        // processSquare refuses here (its default), so a second cut would refuse the import.
        val prepared = assertIs<DataResult.Success<PreparedImport>>(transfer(processor = square).prepareImport(source(bytes))).data
        assertEquals(1024 to 1024, prepared.document.personPhotos.single().let { it.width to it.height })
    }

    @Test
    fun anOversizedSquarePersonPhotoIsCutDown() = runTest {
        store(B)
        rows.doc = document(emptyList(), listOf(personRow(1, B)))
        val (bytes, _) = exportBytes()
        val big = object : com.lattice.core.data.photos.PhotoProcessor {
            override fun process(source: ByteArray) = ProcessedPhoto(source, source, 2048, 2048)
            override fun processSquare(source: ByteArray, crop: SquareCrop) = ProcessedPhoto(source, source, 1024, 1024)
        }
        val prepared = assertIs<DataResult.Success<PreparedImport>>(transfer(processor = big).prepareImport(source(bytes))).data
        assertEquals(1024 to 1024, prepared.document.personPhotos.single().let { it.width to it.height })
        // The first, too big, copy is gone from the staging folder.
        assertEquals(2, File(root, prepared.stagingName!!).list()!!.size)
    }

    @Test
    fun thePhotoCountCoversBothLists() = runTest {
        val doc = document(listOf(row(1, A)), listOf(personRow(1, B)))
        val bytes = zip("backup.json" to json(doc), "photos/$A.jpg" to image(A), "photos/$B.jpg" to image(B))
        val prepared = assertIs<DataResult.Success<PreparedImport>>(transfer().prepareImport(source(bytes))).data
        assertEquals(2, prepared.photoCount)
        transfer().discard(prepared)
    }

    @Test
    fun aMissingPersonImageIsRefused() = runTest {
        val doc = document(listOf(row(1, A)), listOf(personRow(1, B)))
        assertRefused(transfer().prepareImport(source(zip("backup.json" to json(doc), "photos/$A.jpg" to image(A)))))
        // Also when the other image comes before backup.json in the archive.
        assertRefused(transfer().prepareImport(source(zip("photos/$A.jpg" to image(A), "backup.json" to json(doc)))))
        // And a person's image the processor refuses.
        assertRefused(
            transfer().prepareImport(
                source(
                    zip(
                        "backup.json" to json(document(emptyList(), listOf(personRow(1, B)))),
                        "photos/$B.jpg" to byteArrayOf(),
                    ),
                ),
            ),
        )
    }

    @Test
    fun anImageNoRowListsIsStillIgnoredWithPeoplesPhotos() = runTest {
        val doc = document(emptyList(), listOf(personRow(1, B)))
        val bytes = zip("photos/$C.jpg" to image(C), "backup.json" to json(doc), "photos/$B.jpg" to image(B))
        importBytes(bytes)
        assertEquals(1, files.dir.list().orEmpty().count { it.endsWith(".img") })
        assertContentEquals(image(B), readStored(rows.doc.personPhotos.single().fileName))
    }

    @Test
    fun anUnreadablePersonPhotoIsLeftOutAndCounted() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)), listOf(personRow(1, B))) // B has no file
        val (bytes, report) = exportBytes()
        assertEquals(1, report.photosLeftOut)
        val entries = zipEntries(bytes)
        val exported = BackupCodec.decode(entries.getValue("backup.json"))
        assertEquals(emptyList(), exported.personPhotos)
        assertEquals(listOf(A), exported.photos.map { it.fileName })
        assertFalse("photos/$B.jpg" in entries)
        // The person stays; only the photo is gone.
        assertEquals(listOf(1L), exported.people.map { it.id })
        importBytes(bytes)
        assertEquals(emptyList(), rows.doc.personPhotos)
    }

    @Test
    fun importWaitsForStartUpMaintenance() = runTest {
        store(A)
        val before = document(listOf(row(1, A)))
        rows.doc = before
        val bytes = zip("backup.json" to json(document(listOf(row(1, B)))), "photos/$B.jpg" to image(B))
        val t = transfer()

        // Prepare is held at the gate: nothing is staged yet.
        var reached = kotlinx.coroutines.CompletableDeferred<Unit>()
        var gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        readyHook = {
            reached.complete(Unit)
            gate.await()
        }
        val preparing = async(kotlinx.coroutines.Dispatchers.Default) { t.prepareImport(source(bytes)) }
        reached.await()
        assertNoStaging()
        assertFalse(preparing.isCompleted)
        gate.complete(Unit)
        val prepared = assertIs<DataResult.Success<PreparedImport>>(preparing.await()).data
        val staging = File(root, assertNotNull(prepared.stagingName))
        assertTrue(staging.isDirectory)

        // Commit is held at its own gate: no marker, no row change, the staging is untouched.
        reached = kotlinx.coroutines.CompletableDeferred()
        gate = kotlinx.coroutines.CompletableDeferred()
        val committing = async(kotlinx.coroutines.Dispatchers.Default) { t.commitImport(prepared) }
        reached.await()
        assertFalse(committing.isCompleted)
        assertEquals(before, rows.doc)
        assertFalse(File(root, "photos-swap").exists())
        assertTrue(staging.isDirectory)
        assertContentEquals(image(A), readStored(A))
        gate.complete(Unit)
        assertIs<DataResult.Success<Unit>>(committing.await())
        assertContentEquals(image(B), readStored(nameOf(1)))
        assertEquals(2, readyCalls)
    }

    @Test
    fun zipSlipIsRefused() = runTest {
        val doc = document(emptyList())
        assertRefused(transfer().prepareImport(source(zip("backup.json" to json(doc), "photos/../x.jpg" to byteArrayOf(1)))))
        assertRefused(transfer().prepareImport(source(zip("backup.json" to json(doc), "/photos/$A.jpg" to byteArrayOf(1)))))
        assertRefused(transfer().prepareImport(source(zip("backup.json" to json(doc), "photos\\$A.jpg" to byteArrayOf(1)))))
        assertRefused(transfer().prepareImport(source(zip("backup.json" to json(doc), "photos/" to byteArrayOf()))))
    }

    @Test
    fun unknownEntryIsRefused() = runTest {
        val doc = document(emptyList())
        assertRefused(transfer().prepareImport(source(zip("backup.json" to json(doc), "notes.txt" to byteArrayOf(1)))))
        assertRefused(transfer().prepareImport(source(zip("photos/$A.png" to byteArrayOf(1), "backup.json" to json(doc)))))
    }

    @Test
    fun rowWithoutImageIsRefused() = runTest {
        val doc = document(listOf(row(1, A), row(2, B)))
        assertRefused(transfer().prepareImport(source(zip("backup.json" to json(doc), "photos/$A.jpg" to image(A)))))
        // Also when the image comes before backup.json in the archive.
        assertRefused(transfer().prepareImport(source(zip("photos/$A.jpg" to image(A), "backup.json" to json(doc)))))
        // A zip without backup.json.
        assertRefused(transfer().prepareImport(source(zip("photos/$A.jpg" to image(A)))))
        // A listed image the processor refuses.
        assertRefused(transfer().prepareImport(source(zip("backup.json" to json(document(listOf(row(1, A)))), "photos/$A.jpg" to byteArrayOf()))))
    }

    @Test
    fun anOversizeImageAfterTheJournalIsRefusedNotUnpacked() = runTest {
        // Code scanning alert #1: a skipped entry was inflated in full by the next nextEntry, with
        // no cap: it is now read with the image cap, and over it the import is refused.
        val cap = image(A).size.toLong()
        assertRefused(
            transfer(imageCap = cap).prepareImport(
                source(
                    zip(
                        "backup.json" to json(document(emptyList())),
                        "photos/$C.jpg" to ByteArray(cap.toInt() + 1),
                    ),
                ),
            ),
        )
    }

    @Test
    fun anOversizeImageBeforeTheJournalIsRefused() = runTest {
        val cap = image(A).size.toLong()
        val bytes = zip(
            "photos/$C.jpg" to ByteArray(cap.toInt() + 1),
            "backup.json" to json(document(listOf(row(1, A)))),
            "photos/$A.jpg" to image(A),
        )
        assertRefused(transfer(imageCap = cap).prepareImport(source(bytes)))
    }

    @Test
    fun theUnpackedTotalIsCappedLikeTheFile() = runTest {
        // Many entries under the image cap still may not unpack to more than the file cap: zeros
        // compress to almost nothing, so the zip itself stays far under it.
        val bytes = zip(
            "backup.json" to json(document(emptyList())),
            "photos/$A.jpg" to ByteArray(600),
            "photos/$B.jpg" to ByteArray(600),
            "photos/$C.jpg" to ByteArray(600),
        )
        val cap = 1_500L
        assertTrue(bytes.size < cap)
        assertRefused(transfer(zipCap = cap, jsonCap = cap).prepareImport(source(bytes)))
    }

    @Test
    fun imagesAtTheCapAreRead() = runTest {
        val cap = image(A).size.toLong()
        val bytes = zip("photos/$A.jpg" to image(A), "backup.json" to json(document(listOf(row(1, A)))), "photos/$C.jpg" to ByteArray(cap.toInt()))
        assertIs<DataResult.Success<PreparedImport>>(transfer(imageCap = cap).prepareImport(source(bytes)))
    }

    @Test
    fun extraImageIsIgnored() = runTest {
        val doc = document(listOf(row(1, A)))
        val bytes = zip(
            "photos/$C.jpg" to byteArrayOf(), // before backup.json, and undecodable: still ignored
            "backup.json" to json(doc),
            "photos/$A.jpg" to image(A),
            "photos/$B.jpg" to image(B),
        )
        val t = transfer()
        val prepared = assertIs<DataResult.Success<PreparedImport>>(t.prepareImport(source(bytes))).data
        assertEquals(1, prepared.photoCount)
        val fresh = prepared.document.photos.single().fileName
        val staged = File(root, assertNotNull(prepared.stagingName)).list().orEmpty().toSet()
        assertEquals(setOf("$fresh.img", "$fresh.thumb"), staged)
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        assertEquals(setOf("$fresh.img", "$fresh.thumb"), files.dir.list().orEmpty().toSet())
    }

    @Test
    fun oversizedZipIsRefused() = runTest {
        val bytes = zip("backup.json" to json(document(listOf(row(1, A)))), "photos/$A.jpg" to ByteArray(20_000).also { java.util.Random(1).nextBytes(it) })
        assertRefused(transfer(zipCap = 4_000).prepareImport(source(bytes)))
        assertIs<DataResult.Success<PreparedImport>>(transfer(zipCap = 1_000_000).prepareImport(source(bytes)))
    }

    @Test
    fun aFileThatIsNotAZipIsRefused() = runTest {
        for (bytes in listOf(json(document(emptyList())), "hello".encodeToByteArray(), byteArrayOf())) {
            val error = assertIs<DataResult.Error>(transfer().prepareImport(source(bytes)))
            assertEquals(
                BackupProblem.NOT_A_ZIP,
                assertIs<BackupFormatException>(error.throwable).problem,
            )
            assertNoStaging()
        }
        assertEquals(0, renewCalls)
    }

    @Test
    fun aZipOfAnOlderFormatIsRefusedAndLeavesNothing() = runTest {
        val old = json(document(listOf(row(1, A)))).decodeToString()
            .replace("\"formatVersion\":$BACKUP_FORMAT_VERSION", "\"formatVersion\":3").encodeToByteArray()
        assertRefused(transfer().prepareImport(source(zip("photos/$A.jpg" to image(A), "backup.json" to old))))
    }

    @Test
    fun anExportWithoutPhotosRemovesPhotos() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val t = transfer()
        val prepared = assertIs<DataResult.Success<PreparedImport>>(t.prepareImport(source(noPhotosZip()))).data
        assertEquals(0, prepared.photoCount)
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        assertTrue(rows.doc.photos.isEmpty())
        assertTrue(files.dir.list().orEmpty().isEmpty())
        assertNoStaging()
        assertEquals(1, renewCalls) // every zip import makes sure a photo key exists first
        assertFalse(File(root, "photos-swap").exists())
    }

    @Test
    fun aFailedCommitChangesNothing() = runTest {
        store(A)
        val before = document(listOf(row(1, A)))
        rows.doc = before
        val bytes = zip("backup.json" to json(document(listOf(row(1, B)))), "photos/$B.jpg" to image(B))
        val t = transfer()
        val prepared = assertIs<DataResult.Success<PreparedImport>>(t.prepareImport(source(bytes))).data
        rows.failReplace = true
        assertIs<DataResult.Error>(t.commitImport(prepared))
        assertEquals(before, rows.doc)
        assertContentEquals(image(A), readStored(A))
        assertNull(files.readBlob(B, PhotoVariant.FULL))
        assertNoStaging()
        assertFalse(File(root, "photos-swap").exists())
    }

    @Test
    fun discardDeletesStaging() = runTest {
        val bytes = zip("backup.json" to json(document(listOf(row(1, A)))), "photos/$A.jpg" to image(A))
        val t = transfer()
        val prepared = assertIs<DataResult.Success<PreparedImport>>(t.prepareImport(source(bytes))).data
        assertTrue(File(root, assertNotNull(prepared.stagingName)).isDirectory)
        t.discard(prepared)
        assertNoStaging()
    }

    @Test
    fun notABackupIsRefused() = runTest {
        assertRefused(transfer().prepareImport(source("hello".encodeToByteArray())))
        assertRefused(transfer().prepareImport(source("PK not really a zip".encodeToByteArray())))
    }

    @Test
    fun anErrorAfterTheRowsChangedStillSwapsThePhotos() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val t = transfer()
        val prepared = prepare(t, zip("backup.json" to json(document(listOf(row(1, B)))), "photos/$B.jpg" to image(B)))
        rows.applyThenFail = true
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        assertContentEquals(image(B), readStored(nameOf(1)))
        assertNull(files.readBlob(A, PhotoVariant.FULL))
        assertNoStaging()
        assertFalse(File(root, "photos-swap").exists())
    }

    @Test
    fun aFailedSwapAfterCommitKeepsTheMarkerAndBlocksTheNextCommit() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val t = transfer()
        val first = prepare(t, zip("backup.json" to json(document(listOf(row(1, B)))), "photos/$B.jpg" to image(B)))
        blockPhotosMove = true
        // The rows are replaced, so the import succeeded; the swap is left to recovery.
        assertIs<DataResult.Success<Unit>>(t.commitImport(first))
        assertTrue(File(root, "photos-swap").exists())
        assertTrue(File(root, assertNotNull(first.stagingName)).isDirectory)

        // A second import cannot overwrite the pending marker while the swap still fails.
        val second = prepare(t, zip("backup.json" to json(document(listOf(row(1, C)))), "photos/$C.jpg" to image(C)))
        assertIs<DataResult.Error>(t.commitImport(second))
        assertEquals(first.document.photos, rows.doc.photos)
        assertTrue(File(root, assertNotNull(first.stagingName)).isDirectory, "the first import's photos are kept")
        assertFalse(File(root, assertNotNull(second.stagingName)).exists())

        // Start-up recovery finishes the first import.
        blockPhotosMove = false
        swap.recover()
        assertContentEquals(image(B), readStored(nameOf(1)))
        assertFalse(File(root, "photos-swap").exists())
        assertFalse(File(root, "photos-old").exists())
        assertNoStaging()
    }

    @Test
    fun aRetryOrDiscardNeverDeletesTheMarkedStaging() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val t = transfer()
        val prepared = prepare(t, zip("backup.json" to json(document(listOf(row(1, B)))), "photos/$B.jpg" to image(B)))
        // The rows change but an error is reported, and the swap cannot finish: the rows were
        // replaced, so it is a success; the marker stays for start-up recovery.
        rows.applyThenFail = true
        blockPhotosMove = true
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        assertTrue(File(root, "photos-swap").exists())
        val staging = File(root, assertNotNull(prepared.stagingName))

        rows.applyThenFail = false
        assertIs<DataResult.Error>(t.commitImport(prepared)) // retry
        assertTrue(staging.isDirectory)
        t.discard(prepared)
        assertTrue(staging.isDirectory)

        blockPhotosMove = false
        swap.recover()
        val fresh = nameOf(1)
        assertContentEquals(image(B), readStored(fresh))
        assertEquals(setOf("$fresh.img", "$fresh.thumb"), files.dir.list().orEmpty().toSet())
        assertFalse(File(root, "photos-swap").exists())
        assertNoStaging()
    }

    @Test
    fun aPendingMarkerIsResolvedBeforeTheNextCommit() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val t = transfer()
        val first = prepare(t, zip("backup.json" to json(document(listOf(row(1, B)))), "photos/$B.jpg" to image(B)))
        blockPhotosMove = true
        assertIs<DataResult.Success<Unit>>(t.commitImport(first))
        blockPhotosMove = false
        val second = prepare(t, zip("backup.json" to json(document(listOf(row(1, C)))), "photos/$C.jpg" to image(C)))
        assertIs<DataResult.Success<Unit>>(t.commitImport(second))
        val fresh = nameOf(1)
        assertContentEquals(image(C), readStored(fresh))
        assertEquals(setOf("$fresh.img", "$fresh.thumb"), files.dir.list().orEmpty().toSet())
        assertNoStaging()
        assertFalse(File(root, "photos-swap").exists())
    }

    @Test
    fun backupJsonOverItsCapIsRefused() = runTest {
        val doc = json(document(emptyList()))
        val inZip = noPhotosZip()
        assertRefused(transfer(jsonCap = doc.size - 1L).prepareImport(source(inZip)))
        val atCap = transfer(jsonCap = doc.size.toLong())
        atCap.discard(prepare(atCap, inZip))
    }

    @Test
    fun aSecondBackupJsonIsRefused() = runTest {
        val doc = json(document(emptyList()))
        assertRefused(transfer().prepareImport(source(renamed(zip("backup.json" to doc, "backup.jsoX" to doc), "backup.jsoX", "backup.json"))))
    }

    @Test
    fun aRepeatedImageIsRefused() = runTest {
        val doc = json(document(listOf(row(1, A))))
        val bytes = zip("backup.json" to doc, "photos/$A.jpg" to image(A), "photos/$B.jpg" to image(A))
        assertRefused(transfer().prepareImport(source(renamed(bytes, B, A))))
    }

    @Test
    fun aMalformedEntryNameIsRefused() = runTest {
        // Invalid UTF-8 in a local header's name: ZipInputStream throws IllegalArgumentException.
        val bytes = zip("backup.json" to json(document(emptyList())))
        val name = "backup.json".encodeToByteArray()
        val at = indexOf(bytes, name)
        bytes[at] = 0xC3.toByte()
        bytes[at + 1] = 0x28
        assertRefused(transfer().prepareImport(source(bytes)))
    }

    @Test
    fun aSourceThatStopsReturningDataFails() = runTest {
        val result = transfer().prepareImport({ 0 })
        assertIs<DataResult.Error>(result)
        assertNoStaging()
    }

    @Test
    fun exportStoresImagesUncompressed() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val (bytes, _) = exportBytes()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name.startsWith("photos/")) assertEquals(ZipEntry.STORED, e.method)
            }
        }
    }

    @Test
    fun cancellingWhileStagingLeavesNoStagingFolder() = runTest {
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val release = java.util.concurrent.CountDownLatch(1)
        val slow = com.lattice.core.data.photos.PhotoProcessor { src ->
            started.complete(Unit)
            release.await()
            ProcessedPhoto(src, src, 640, 480)
        }
        val bytes = zip(
            "backup.json" to json(document(listOf(row(1, A), row(2, B)))),
            "photos/$A.jpg" to image(A),
            "photos/$B.jpg" to image(B),
        )
        val t = transfer(processor = slow)
        val job = launch(kotlinx.coroutines.Dispatchers.Default) { t.prepareImport(source(bytes)) }
        started.await()
        job.cancel()
        release.countDown()
        job.join()
        assertNoStaging()
    }

    @Test
    fun aRolledBackImportNeverInstallsItsPhotosEvenUnderTheLiveNames() = runTest {
        // The backup reuses the live name A with other bytes; the transaction rolls back.
        store(A)
        val before = document(listOf(row(1, A)))
        rows.doc = before
        val t = transfer()
        val prepared = prepare(t, zip("backup.json" to json(document(listOf(row(1, A)))), "photos/$A.jpg" to "other".encodeToByteArray()))
        rows.failReplace = true
        assertIs<DataResult.Error>(t.commitImport(prepared))
        assertEquals(before, rows.doc)
        assertContentEquals(image(A), readStored(A))
        assertEquals(setOf("$A.img", "$A.thumb"), files.dir.list().orEmpty().toSet())
        assertNoStaging()
        assertFalse(File(root, "photos-swap").exists())
    }

    @Test
    fun aCommittedImportWhoseSwapFailsSucceedsAndRecoveryInstallsIt() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val t = transfer()
        val prepared = prepare(t, zip("backup.json" to json(document(listOf(row(1, B)))), "photos/$B.jpg" to image(B)))
        rows.applyThenFail = true
        blockPhotosMove = true
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        assertTrue(File(root, "photos-swap").exists())
        assertTrue(File(root, assertNotNull(prepared.stagingName)).isDirectory)

        blockPhotosMove = false
        swap.recover()
        assertContentEquals(image(B), readStored(nameOf(1)))
        assertNull(files.readBlob(A, PhotoVariant.FULL))
        assertFalse(File(root, "photos-swap").exists())
        assertNoStaging()
    }

    @Test
    fun exportFinishesAPendingSwapFirst() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val t = transfer()
        val prepared = prepare(t, zip("backup.json" to json(document(listOf(row(1, B)))), "photos/$B.jpg" to image(B)))
        blockPhotosMove = true
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        blockPhotosMove = false

        val (bytes, report) = exportBytes(t)
        assertEquals(0, report.photosLeftOut)
        assertContentEquals(image(B), zipEntries(bytes)["photos/${nameOf(1)}.jpg"])
        assertFalse(File(root, "photos-swap").exists())
    }

    @Test
    fun exportFailsWhileASwapCannotFinish() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val t = transfer()
        val prepared = prepare(t, zip("backup.json" to json(document(listOf(row(1, B)))), "photos/$B.jpg" to image(B)))
        blockPhotosMove = true
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))

        val out = ByteArrayOutputStream()
        assertIs<DataResult.Error>(t.export { b, o, l -> out.write(b, o, l) })
        assertEquals(0, out.size())
        assertTrue(File(root, "photos-swap").exists())
    }

    // --- encrypted (#195) ---

    /** A journal with one photo, exported encrypted; the phone then holds nothing of it. */
    private suspend fun encryptedExport(): ByteArray {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        exportLocks.set = lock.make(password, code)
        val (bytes, report) = exportBytes()
        assertTrue(report.encrypted)
        files.delete(listOf(A))
        rows.doc = document(emptyList())
        exportLocks.set = null
        return bytes
    }

    private fun problemOf(result: DataResult<PreparedImport>) = assertIs<BackupFormatException>(assertIs<DataResult.Error>(result).throwable).problem

    @Test
    fun anEncryptedExportRestoresWithEitherSecret() = runTest {
        val bytes = encryptedExport()
        for (secret in listOf(password, code)) {
            val prepared = assertIs<DataResult.Success<PreparedImport>>(transfer().prepareImport(source(bytes), secret)).data
            assertEquals(1, prepared.photoCount)
            assertIs<DataResult.Success<Unit>>(transfer().commitImport(prepared))
            assertContentEquals(image(A), readStored(nameOf(1)))
            assertNoStaging()
        }
        // The phone it was restored on goes on encrypting with the same password.
        assertEquals(2, exportLocks.adopted.size)
        val key = assertIs<Unlocking.Opened>(exportLocks.adopted.first().let { lock.open(it.password, it.recoveryCode, password) }).key
        assertEquals(exportLocks.adopted.first().publicHalf, key.publicHalf)
    }

    /** Nothing of the journal can be read in it: not its text, not a photo, not even a photo's name. */
    @Test
    fun anEncryptedExportShowsNothing() = runTest {
        val bytes = encryptedExport().toString(Charsets.ISO_8859_1)
        for (told in listOf("backup.json", A, "image-", "entries")) assertFalse(told in bytes, told)
    }

    @Test
    fun anEncryptedBackupAsksForItsPassword() = runTest {
        val bytes = encryptedExport()
        assertEquals(BackupProblem.LOCKED, problemOf(transfer().prepareImport(source(bytes))))
        assertEquals(BackupProblem.WRONG_SECRET, problemOf(transfer().prepareImport(source(bytes), "not it at all")))
        assertNoStaging()
        assertEquals(0, renewCalls)
        assertTrue(rows.doc.photos.isEmpty())
    }

    /** Everything inside is whole and staged before the file proves not to be one Lattice made: the photos must go again. */
    @Test
    fun aBackupThatIsWrongOnlyAtItsEndLeavesNothing() = runTest {
        val members = zipEntries(encryptedExport()).toList() + ("notes.txt" to "extra".toByteArray())
        val result = transfer().prepareImport(source(zip(*members.toTypedArray())), password)
        assertEquals(1, renewCalls) // it got as far as the inside
        assertEquals(BackupProblem.DAMAGED_ZIP, problemOf(result))
        assertNoStaging()
    }

    @Test
    fun aDamagedEncryptedBackupIsRefusedAndLeavesNothing() = runTest {
        val bytes = encryptedExport()
        val cuts = listOf(bytes.size - 1, bytes.size - 30, bytes.size - 200, bytes.size / 2).map { bytes.copyOf(it) }
        val flipped = bytes.copyOf().also { it[bytes.size - 600] = (it[bytes.size - 600] + 1).toByte() }
        for (broken in cuts + flipped) {
            val result = transfer().prepareImport(source(broken), password)
            if (result is DataResult.Success) {
                // Only the zip's own closing directory is missing: every encrypted byte was there and confirmed.
                assertEquals(1, result.data.photoCount)
                transfer().discard(result.data)
            } else {
                assertEquals(BackupProblem.DAMAGED_ZIP, problemOf(result))
            }
            assertNoStaging()
        }
        assertEquals(BackupProblem.DAMAGED_ZIP, problemOf(transfer().prepareImport(source(flipped), password)))
    }

    /** The one thing that must never happen: a readable file where an encrypted one was asked for. */
    @Test
    fun anExportThatCantBeEncryptedWritesNothing() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        exportLocks.unreadable = true
        val out = ByteArrayOutputStream()
        val error = assertIs<DataResult.Error>(transfer().export { b, o, l -> out.write(b, o, l) })
        assertIs<EncryptionUnreadableException>(error.throwable)
        assertEquals(0, out.size())
    }

    @Test
    fun aReadableExportIsMadeOnlyWhenAskedFor() = runTest {
        rows.doc = document(emptyList())
        exportLocks.set = lock.make(password, code)
        val out = ByteArrayOutputStream()
        val report = assertIs<DataResult.Success<ExportReport>>(transfer().export(ExportForm.PLAIN) { b, o, l -> out.write(b, o, l) }).data
        assertFalse(report.encrypted)
        assertEquals(setOf("backup.json"), zipEntries(out.toByteArray()).keys)
    }

    /** For Google's backup, which takes little (#195): everything else is there, and it restores. */
    @Test
    fun anExportWithoutPhotosIsWholeButForThem() = runTest {
        store(A)
        val original = document(listOf(row(1, A)))
        rows.doc = original
        exportLocks.set = lock.make(password, code)
        val out = ByteArrayOutputStream()
        val report = assertIs<DataResult.Success<ExportReport>>(transfer().export(photos = false) { b, o, l -> out.write(b, o, l) }).data
        assertEquals(ExportReport(photosLeftOut = 0, encrypted = true), report)
        val prepared = assertIs<DataResult.Success<PreparedImport>>(transfer().prepareImport(source(out.toByteArray()), password)).data
        assertEquals(0, prepared.photoCount)
        assertEquals(original.copy(photos = emptyList()), prepared.document.copy(exportedAt = original.exportedAt))
    }

    /** Encrypted or not, an export an import would refuse as too big must fail (the cap is on what is inside). */
    @Test
    fun theCapHoldsForWhatIsInside() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val plain = exportBytes().first.size.toLong()
        exportLocks.set = lock.make(password, code)
        for (cap in listOf(plain - 1, plain)) {
            val out = ByteArrayOutputStream()
            val exported = transfer(zipCap = cap).export { b, o, l -> out.write(b, o, l) }
            if (exported is DataResult.Success) {
                assertIs<DataResult.Success<PreparedImport>>(transfer(zipCap = cap).prepareImport(source(out.toByteArray()), password), "cap $cap")
            } else {
                assertEquals(BackupPart.ZIP, assertIs<BackupTooLargeException>(assertIs<DataResult.Error>(exported).throwable).part)
            }
        }
        val whole = exportBytes().first
        assertEquals(BackupProblem.TOO_BIG, problemOf(transfer(zipCap = 200).prepareImport(source(whole), password)))
    }

    @Test
    fun aRestoreWhoseLocksCantBeKeptChangesNothing() = runTest {
        // Else the next daily backup of the restored journal would be readable (CodeRabbit on #218).
        val bytes = encryptedExport()
        exportLocks.refuses = true
        val prepared = assertIs<DataResult.Success<PreparedImport>>(transfer().prepareImport(source(bytes), password)).data
        assertIs<DataResult.Error>(transfer().commitImport(prepared))
        assertTrue(rows.doc.photos.isEmpty())
        assertNoStaging()
    }

    @Test
    fun aRestoreThatFailsGivesTheLocksBack() = runTest {
        val bytes = encryptedExport()
        val prepared = assertIs<DataResult.Success<PreparedImport>>(transfer().prepareImport(source(bytes), password)).data
        rows.failReplace = true
        assertIs<DataResult.Error>(transfer().commitImport(prepared))
        assertTrue(exportLocks.adopted.isEmpty())
    }

    @Test
    fun anOrdinaryBackupBringsNoLocks() = runTest {
        rows.doc = document(emptyList())
        importBytes(exportBytes().first)
        assertTrue(exportLocks.adopted.isEmpty())
    }

    @Test
    fun exportOverTheRestoreCapFails() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val small = transfer(zipCap = 200)
        val error = assertIs<DataResult.Error>(small.export { _, _, _ -> })
        assertEquals(BackupPart.ZIP, assertIs<BackupTooLargeException>(error.throwable).part)
        // backup.json over the JSON cap is refused too.
        val tinyJson = transfer(jsonCap = 10)
        assertEquals(BackupPart.JSON, assertIs<BackupTooLargeException>(assertIs<DataResult.Error>(tinyJson.export { _, _, _ -> }).throwable).part)
        // At a cap it fits, it succeeds.
        exportBytes(transfer(zipCap = 1_000_000))
    }

    @Test
    fun anExportThatWouldUnpackPastTheCapFails() = runTest {
        // CodeRabbit on #81: import holds photos plus the raw backup.json to the zip cap, so an
        // export whose zip fits only because backup.json compresses could never be restored.
        store(A)
        val doc = document(listOf(row(1, A)))
        rows.doc = doc.copy(entries = doc.entries.map { it.copy(text = "a".repeat(5_000)) })
        val (zipped, _) = exportBytes(transfer())
        assertTrue(zipped.size < 5_000) // the zip fits a cap the unpacked bytes don't
        val error = assertIs<DataResult.Error>(transfer(zipCap = 5_000).export { _, _, _ -> })
        assertIs<BackupTooLargeException>(error.throwable)
    }

    @Test
    fun aPhotoFreeImportWhoseRowsCommittedBeforeAnErrorSucceeds() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val t = transfer()
        val prepared = prepare(t, noPhotosZip())
        rows.applyThenFail = true
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        assertTrue(rows.doc.photos.isEmpty())
        assertFalse(File(root, "photos-swap").exists())
        assertNoStaging()
    }

    @Test
    fun aPhotoFreeImportMissingBuiltInsWhoseRowsCommittedBeforeAnErrorSucceeds() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        rows.restoreBuiltIns = true
        val t = transfer()
        val prepared = prepare(t, noPhotosZip())
        rows.applyThenFail = true
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        assertTrue(rows.doc.photos.isEmpty())
        assertNoStaging()
    }

    @Test
    fun aPhotoFreeImportMissingBuiltInsThatRolledBackFails() = runTest {
        store(A)
        val before = document(listOf(row(1, A))).copy(
            detailCategories = listOf(DetailCategoryRow(900, "Notes", "notes", 0, false)),
        )
        rows.doc = before
        rows.restoreBuiltIns = true
        val t = transfer()
        val prepared = prepare(t, noPhotosZip())
        rows.failReplace = true
        assertIs<DataResult.Error>(t.commitImport(prepared))
        assertEquals(before, rows.doc)
        assertContentEquals(image(A), readStored(A))
        assertNoStaging()
    }

    @Test
    fun aPhotoFreeImportThatRolledBackFails() = runTest {
        store(A)
        val before = document(listOf(row(1, A)))
        rows.doc = before
        val t = transfer()
        val prepared = prepare(t, noPhotosZip())
        rows.failReplace = true
        assertIs<DataResult.Error>(t.commitImport(prepared))
        assertEquals(before, rows.doc)
        assertContentEquals(image(A), readStored(A))
        assertNoStaging()
    }

    @Test
    fun aCommittedStagingWhoseAdoptionFailsBlocksExport() = runTest {
        // A committed import lost its marker, and start-up adoption cannot move the folder.
        val fresh = "00000000-0000-0000-0000-0000000000dd"
        store(A)
        rows.doc = document(listOf(row(1, fresh)))
        val staging = File(root, "photos-import-1").apply { mkdirs() }
        files.write(staging, fresh, PhotoVariant.FULL, cipher.encrypt(image(B), files.fileName(fresh, PhotoVariant.FULL)))
        files.write(staging, fresh, PhotoVariant.THUMB, cipher.encrypt(image(B), files.fileName(fresh, PhotoVariant.THUMB)))
        swap.markCommitting(staging)
        blockPhotosMove = true
        kotlin.test.assertFailsWith<java.io.IOException> { swap.recover() }
        assertTrue(swap.hasPendingSwap())
        assertIs<DataResult.Error>(transfer().export { _, _, _ -> })
        assertTrue(staging.isDirectory)

        blockPhotosMove = false
        swap.recover()
        assertFalse(swap.hasPendingSwap())
        assertContentEquals(image(B), readStored(fresh))
    }

    @Test
    fun aPhotosOldThatRecoveryCannotMoveBackBlocksExport() = runTest {
        // No marker: an undo stopped after photos/ went to photos-old, and recovery cannot move it back.
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val old = File(root, "photos-old")
        assertTrue(files.dir.renameTo(old))
        blockPhotosMove = true
        kotlin.test.assertFailsWith<java.io.IOException> { swap.recover() }
        assertTrue(swap.hasPendingSwap())
        val out = ByteArrayOutputStream()
        assertIs<DataResult.Error>(transfer().export { b, o, l -> out.write(b, o, l) })
        assertEquals(0, out.size())

        blockPhotosMove = false
        swap.recover()
        assertFalse(swap.hasPendingSwap())
        assertContentEquals(image(A), readStored(A))
        exportBytes()
    }

    @Test
    fun aPhotosOldThatRecoveryCannotMoveBackBlocksACommit() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val (backup, _) = exportBytes()
        val t = transfer()
        val prepared = prepare(t, backup)
        val old = File(root, "photos-old")
        assertTrue(files.dir.renameTo(old))
        blockPhotosMove = true
        kotlin.test.assertFailsWith<java.io.IOException> { swap.recover() }
        assertTrue(swap.hasPendingSwap())
        val before = rows.doc

        val refused = assertIs<DataResult.Error>(t.commitImport(prepared)).throwable
        assertEquals(BackupProblem.SWAP_PENDING, assertIs<BackupFormatException>(assertIs<AppError.Unexpected>(refused).cause).problem)
        assertEquals(before, rows.doc) // rows untouched
        assertTrue(old.isDirectory) // the stuck photos are not discarded
        assertNoStaging() // this import's never-committed staging is not left behind

        blockPhotosMove = false
        swap.recover()
        assertContentEquals(image(A), readStored(A))
    }

    private suspend fun prepare(t: ZipBackupTransfer, bytes: ByteArray): PreparedImport =
        assertIs<DataResult.Success<PreparedImport>>(t.prepareImport(source(bytes))).data

    /** Renames every occurrence of [from] in the archive's headers to [to] (same length). */
    private fun renamed(bytes: ByteArray, from: String, to: String): ByteArray {
        require(from.length == to.length)
        val f = from.encodeToByteArray()
        val r = to.encodeToByteArray()
        var at = indexOf(bytes, f)
        while (at >= 0) {
            r.copyInto(bytes, at)
            at = indexOf(bytes, f)
        }
        return bytes
    }

    private fun indexOf(bytes: ByteArray, part: ByteArray): Int {
        outer@ for (i in 0..bytes.size - part.size) {
            for (j in part.indices) if (bytes[i + j] != part[j]) continue@outer
            return i
        }
        return -1
    }

    /** An export with no photos: only `backup.json`. */
    private fun noPhotosZip(doc: BackupDocument = document(emptyList())): ByteArray = zip("backup.json" to json(doc))

    companion object {
        fun document(photos: List<PhotoRow>, personPhotos: List<PersonPhotoRow> = emptyList()) = BackupDocument(
            exportedAt = Instant.fromEpochMilliseconds(1_000),
            entries = listOf(EntryRow(1, EntryKind.ENTRY, 1_000, "2026-12-06", null, null, "x", 1_000, 1_000)),
            trackers = emptyList(),
            trackerEvents = emptyList(),
            people = personPhotos.map { PersonRow(it.personId, "Person ${it.personId}", 1_000, false) },
            personHandles = personPhotos.map { PersonHandleRow("person${it.personId}", it.personId, true) },
            contacts = emptyList(),
            mentions = emptyList(),
            contexts = emptyList(),
            detailCategories = emptyList(),
            details = emptyList(),
            dates = emptyList(),
            gifts = emptyList(),
            relationshipLabels = emptyList(),
            personLabels = emptyList(),
            personLinks = emptyList(),
            stayInTouch = emptyList(),
            photos = photos,
            personPhotos = personPhotos,
        )
    }
}
