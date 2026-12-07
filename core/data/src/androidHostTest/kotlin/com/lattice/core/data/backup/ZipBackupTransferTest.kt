package com.lattice.core.data.backup

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.photos.PhotoCipher
import com.lattice.core.data.photos.PhotoFiles
import com.lattice.core.data.photos.PhotoSwap
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.photos.ProcessedPhoto
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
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

class ZipBackupTransferTest {
    private val root: File = Files.createTempDirectory("transfer-test").toFile()
    private val clock = FixedAppClock(Instant.parse("2026-12-06T12:00:00Z"))
    private val files = PhotoFiles(root, clock)
    private val cipher = PhotoCipher { ByteArray(32) { it.toByte() } }
    private val rows = FakeRows()
    private var renewCalls = 0
    private var readyCalls = 0

    private val A = "00000000-0000-0000-0000-00000000000a"
    private val B = "00000000-0000-0000-0000-00000000000b"
    private val C = "00000000-0000-0000-0000-00000000000c"

    /** Returns its input as both encodings, at a fixed size; refuses an empty source. */
    private val processor = com.lattice.core.data.photos.PhotoProcessor { src ->
        if (src.isEmpty()) null else ProcessedPhoto(src, src, 640, 480)
    }

    /** When true, moving a folder onto `photos/` fails (a rename the file system refuses). */
    private var blockPhotosMove = false
    private val swap = PhotoSwap(root, { rows.photoFileNames() }) { from, to ->
        if (blockPhotosMove && to.name == "photos") false else from.renameTo(to)
    }

    private fun transfer(
        zipCap: Long = ZipBackupTransfer.MAX_ZIP_BYTES,
        jsonCap: Long = ZipBackupTransfer.MAX_JSON_BYTES,
        processor: com.lattice.core.data.photos.PhotoProcessor = this.processor,
    ) = ZipBackupTransfer(
        rows = rows,
        files = files,
        cipher = cipher,
        processor = processor,
        renewKeyIfUnusable = { renewCalls++ },
        swap = swap,
        clock = clock,
        awaitReady = { readyCalls++ },
        zipCap = zipCap,
        jsonCap = jsonCap,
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
        override suspend fun snapshot() = doc
        override suspend fun replaceAll(doc: BackupDocument): DataResult<Unit> {
            if (failReplace) return DataResult.Error(AppError.DatabaseError.ConstraintViolation("no"))
            this.doc = doc
            if (applyThenFail) return DataResult.Error(AppError.DatabaseError.QueryError(IllegalStateException("after commit")))
            return DataResult.Success(Unit)
        }
        override suspend fun photoFileNames() = doc.photos.map { it.fileName }.toSet()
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

        assertEquals(original.photos.map { it.copy(width = 640, height = 480) }, rows.doc.photos)
        assertEquals(original.entries, rows.doc.entries)
        assertContentEquals(image(A), readStored(A))
        assertContentEquals(image(B), readStored(B))
        val thumb = files.readBlob(A, PhotoVariant.THUMB)
        assertNotNull(thumb)
        assertContentEquals(image(A), cipher.decrypt(thumb, files.fileName(A, PhotoVariant.THUMB)))
        assertNull(files.readBlob(C, PhotoVariant.FULL))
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
        assertEquals(listOf(A), rows.doc.photos.map { it.fileName })
    }

    @Test
    fun importWaitsForStartUpMaintenance() = runTest {
        val (bytes, _) = exportBytes()
        val t = transfer()
        val prepared = prepare(t, bytes)
        assertEquals(1, readyCalls)
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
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
        val staged = File(root, assertNotNull(prepared.stagingName)).list().orEmpty().toSet()
        assertEquals(setOf("$A.img", "$A.thumb"), staged)
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        assertEquals(setOf("$A.img", "$A.thumb"), files.dir.list().orEmpty().toSet())
    }

    @Test
    fun oversizedZipIsRefused() = runTest {
        val bytes = zip("backup.json" to json(document(listOf(row(1, A)))), "photos/$A.jpg" to ByteArray(20_000).also { java.util.Random(1).nextBytes(it) })
        assertRefused(transfer(zipCap = 4_000).prepareImport(source(bytes)))
        assertIs<DataResult.Success<PreparedImport>>(transfer(zipCap = 1_000_000).prepareImport(source(bytes)))
    }

    @Test
    fun v3JsonAloneIsRefused() = runTest {
        assertRefused(transfer().prepareImport(source(json(document(emptyList())))))
        assertEquals(0, renewCalls)
    }

    @Test
    fun v2JsonImportRemovesPhotos() = runTest {
        store(A)
        rows.doc = document(listOf(row(1, A)))
        val v2 = v2Json()
        val t = transfer()
        val prepared = assertIs<DataResult.Success<PreparedImport>>(t.prepareImport(source(v2))).data
        assertEquals(0, prepared.photoCount)
        assertIs<DataResult.Success<Unit>>(t.commitImport(prepared))
        assertTrue(rows.doc.photos.isEmpty())
        assertTrue(files.dir.list().orEmpty().isEmpty())
        assertNoStaging()
        assertEquals(0, renewCalls) // a JSON import writes no photo, so it leaves the key alone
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
        assertEquals(listOf(B), rows.doc.photos.map { it.fileName })
        assertContentEquals(image(B), readStored(B))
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
        assertEquals(listOf(B), rows.doc.photos.map { it.fileName })
        assertTrue(File(root, assertNotNull(first.stagingName)).isDirectory, "the first import's photos are kept")
        assertFalse(File(root, assertNotNull(second.stagingName)).exists())

        // Start-up recovery finishes the first import.
        blockPhotosMove = false
        swap.recover()
        assertContentEquals(image(B), readStored(B))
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
        // The rows change but an error is reported, and the swap cannot finish: the marker stays.
        rows.applyThenFail = true
        blockPhotosMove = true
        assertIs<DataResult.Error>(t.commitImport(prepared))
        assertTrue(File(root, "photos-swap").exists())
        val staging = File(root, assertNotNull(prepared.stagingName))

        rows.applyThenFail = false
        assertIs<DataResult.Error>(t.commitImport(prepared)) // retry
        assertTrue(staging.isDirectory)
        t.discard(prepared)
        assertTrue(staging.isDirectory)

        blockPhotosMove = false
        swap.recover()
        assertContentEquals(image(B), readStored(B))
        assertEquals(setOf("$B.img", "$B.thumb"), files.dir.list().orEmpty().toSet())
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
        assertEquals(listOf(C), rows.doc.photos.map { it.fileName })
        assertEquals(setOf("$C.img", "$C.thumb"), files.dir.list().orEmpty().toSet())
        assertNoStaging()
        assertFalse(File(root, "photos-swap").exists())
    }

    @Test
    fun jsonOverItsCapIsRefused() = runTest {
        val v2 = v2Json()
        assertRefused(transfer(jsonCap = v2.size - 1L).prepareImport(source(v2)))
        val atCap = transfer(jsonCap = v2.size.toLong())
        atCap.discard(prepare(atCap, v2))
        val inZip = zip("backup.json" to json(document(emptyList())))
        assertRefused(transfer(jsonCap = 10).prepareImport(source(inZip)))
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
        val result = transfer().prepareImport { 0 }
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

    /** A format 2 export: no `photos` list. */
    private fun v2Json(): ByteArray {
        val text = json(document(emptyList())).decodeToString()
            .replace("\"formatVersion\":3", "\"formatVersion\":2")
            .replace(",\"photos\":[]", "")
        return text.encodeToByteArray()
    }

    companion object {
        fun document(photos: List<PhotoRow>) = BackupDocument(
            exportedAt = Instant.fromEpochMilliseconds(1_000),
            entries = listOf(EntryRow(1, EntryKind.ENTRY, 1_000, "2026-12-06", null, null, "x", 1_000, 1_000)),
            trackers = emptyList(),
            trackerEvents = emptyList(),
            people = emptyList(),
            personHandles = emptyList(),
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
        )
    }
}
