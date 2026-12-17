package com.lattice.core.data.photos

import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class PhotoFilesTest {
    private val root: File = Files.createTempDirectory("photos-test").toFile()
    private val now = Instant.parse("2026-12-06T12:00:00Z")
    private val files = PhotoFiles(root, FixedAppClock(now))
    private val hour = 3_600_000L

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private val OLD = "00000000-0000-0000-0000-000000000001"
    private val KEPT = "00000000-0000-0000-0000-000000000002"
    private val KEPT_NAME = KEPT
    private val FRESH = "00000000-0000-0000-0000-000000000003"
    private val D = "00000000-0000-0000-0000-000000000004"
    private val X = "00000000-0000-0000-0000-000000000005"
    private val Y = "00000000-0000-0000-0000-000000000006"
    private val N = "00000000-0000-0000-0000-000000000007"
    private val UUID_B = "00000000-0000-0000-0000-000000000008"

    private fun put(name: String, hoursOld: Long, ext: String = "img"): File {
        files.dir.mkdirs()
        val f = File(files.dir, "$name.$ext")
        f.writeBytes(byteArrayOf(1, 2, 3))
        f.setLastModified(now.toEpochMilliseconds() - hoursOld * hour)
        return f
    }

    @Test
    fun sweepDeletesOldUnreferencedFiles() {
        val old = put(OLD, 25)
        val oldThumb = put(OLD, 25, "thumb")
        val kept = put(KEPT, 25)
        files.sweep(setOf(KEPT_NAME))
        assertFalse(old.exists())
        assertFalse(oldThumb.exists())
        assertTrue(kept.exists())
    }

    @Test
    fun sweepDecidesPerPhotoSoARecentFileKeepsItsSibling() {
        // An unsaved photo whose .img is recent but whose .thumb is older than the grace period.
        val img = put(D, 1)
        val thumb = put(D, 25, "thumb")
        files.sweep(emptySet())
        assertTrue(img.exists())
        assertTrue(thumb.exists())
    }

    @Test
    fun sweepBoundaryIs24Hours() {
        val exact = put(OLD, 24)
        val over = put(FRESH, 24)
        over.setLastModified(now.toEpochMilliseconds() - 24 * hour - 1)
        files.sweep(emptySet())
        assertTrue(exact.exists())
        assertFalse(over.exists())
    }

    @Test
    fun badNamesAreIgnored() {
        files.dir.mkdirs()
        val outside = File(root, "x.img").also { it.writeBytes(byteArrayOf(1)) }
        assertEquals(null, files.readBlob("../x", PhotoVariant.FULL))
        files.delete(listOf("../x"))
        assertTrue(outside.exists())
        assertFailsWith<IllegalArgumentException> {
            files.write(files.dir, "../x", PhotoVariant.FULL, byteArrayOf(1))
        }
    }

    @Test
    fun sweepKeepsFreshUnreferencedFiles() {
        val fresh = put(FRESH, 1)
        files.sweep(emptySet())
        assertTrue(fresh.exists())
    }

    @Test
    fun sweepDeletesOldStrayTmpFiles() {
        val oldTmp = put("$X.img", 25, "tmp")
        val freshTmp = put("$Y.img", 1, "tmp")
        files.sweep(setOf(X, Y))
        assertFalse(oldTmp.exists())
        assertTrue(freshTmp.exists())
    }

    @Test
    fun writeLeavesNoTmpAndReadsBack() {
        files.dir.mkdirs()
        files.write(files.dir, N, PhotoVariant.THUMB, byteArrayOf(9, 8))
        assertContentEquals(byteArrayOf(9, 8), files.readBlob(N, PhotoVariant.THUMB))
        assertEquals(listOf("$N.thumb"), files.dir.list()!!.toList())
    }

    @Test
    fun deleteRemovesBothVariants() {
        put(D, 0)
        put(D, 0, "thumb")
        files.delete(listOf(D, "../x", UUID_B))
        assertEquals(0, files.dir.list()!!.size)
    }

    private class FakeProcessor : PhotoProcessor {
        var calls = 0
        override fun process(source: ByteArray): ProcessedPhoto? {
            calls++
            return ProcessedPhoto(ByteArray(40) { 11 }, ByteArray(30) { 22 }, 4, 3)
        }
    }

    private val processor = FakeProcessor()
    private val cipher = PhotoCipher { ByteArray(32) { 5 } }
    private val store = AndroidPhotoStore(files, cipher, processor)

    @Test
    fun oversizedSourceIsRefusedBeforeDecoding() = runTest {
        val result = store.add(ByteArray(50 * 1024 * 1024 + 1))
        val error = (result as DataResult.Error).throwable
        assertEquals(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD), error)
        assertEquals(0, processor.calls)
    }

    @Test
    fun addWritesBothVariantsEncrypted() = runTest {
        val stored = (store.add(ByteArray(10)) as DataResult.Success).data
        assertEquals(4, stored.width)
        assertEquals(3, stored.height)
        val full = File(files.dir, "${stored.fileName}.img")
        val thumb = File(files.dir, "${stored.fileName}.thumb")
        assertTrue(full.exists() && thumb.exists())
        for ((f, plain) in listOf(full to ByteArray(40) { 11 }, thumb to ByteArray(30) { 22 })) {
            val onDisk = f.readBytes()
            assertFalse(onDisk.contentEquals(plain))
            assertFalse(onDisk.toList().windowed(plain.size).any { it == plain.toList() })
        }
        assertContentEquals(ByteArray(40) { 11 }, store.read(stored.fileName, PhotoVariant.FULL))
        assertContentEquals(ByteArray(30) { 22 }, store.read(stored.fileName, PhotoVariant.THUMB))
        store.delete(listOf(stored.fileName))
        assertFalse(full.exists() || thumb.exists())
        assertEquals(null, store.read(stored.fileName, PhotoVariant.FULL))
    }

    @Test
    fun undecodableSourceIsRefused() = runTest {
        val refusing = AndroidPhotoStore(files, cipher, PhotoProcessor { null })
        val error = (refusing.add(ByteArray(3)) as DataResult.Error).throwable
        assertEquals(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD), error)
    }
}
