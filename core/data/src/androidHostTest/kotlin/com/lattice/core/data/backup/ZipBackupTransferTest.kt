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

    private val A = "00000000-0000-0000-0000-00000000000a"
    private val B = "00000000-0000-0000-0000-00000000000b"
    private val C = "00000000-0000-0000-0000-00000000000c"

    /** Returns its input as both encodings, at a fixed size; refuses an empty source. */
    private val processor = com.lattice.core.data.photos.PhotoProcessor { src ->
        if (src.isEmpty()) null else ProcessedPhoto(src, src, 640, 480)
    }

    private fun transfer(zipCap: Long = ZipBackupTransfer.MAX_ZIP_BYTES) = ZipBackupTransfer(
        rows = rows,
        files = files,
        cipher = cipher,
        processor = processor,
        renewKeyIfUnusable = { renewCalls++ },
        swap = PhotoSwap(root) { rows.photoFileNames() },
        clock = clock,
        zipCap = zipCap,
    )

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    // --- fixtures ---

    private class FakeRows : BackupRows {
        var doc: BackupDocument = document(emptyList())
        var failReplace = false
        override suspend fun snapshot() = doc
        override suspend fun replaceAll(doc: BackupDocument): DataResult<Unit> {
            if (failReplace) return DataResult.Error(AppError.DatabaseError.ConstraintViolation("no"))
            this.doc = doc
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
