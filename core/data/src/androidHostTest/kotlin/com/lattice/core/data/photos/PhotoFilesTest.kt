package com.lattice.core.data.photos

import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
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

    private fun put(name: String, hoursOld: Long, ext: String = "img"): File {
        files.dir.mkdirs()
        val f = File(files.dir, "$name.$ext")
        f.writeBytes(byteArrayOf(1, 2, 3))
        f.setLastModified(now.toEpochMilliseconds() - hoursOld * hour)
        return f
    }

    @Test
    fun sweepDeletesOldUnreferencedFiles() {
        val old = put("old", 25)
        val oldThumb = put("old", 25, "thumb")
        val kept = put("kept", 25)
        files.sweep(setOf("kept"))
        assertFalse(old.exists())
        assertFalse(oldThumb.exists())
        assertTrue(kept.exists())
    }

    @Test
    fun sweepKeepsFreshUnreferencedFiles() {
        val fresh = put("fresh", 1)
        files.sweep(emptySet())
        assertTrue(fresh.exists())
    }

    @Test
    fun sweepDeletesOldStrayTmpFiles() {
        val oldTmp = put("x.img", 25, "tmp")
        val freshTmp = put("y.img", 1, "tmp")
        files.sweep(setOf("x", "y"))
        assertFalse(oldTmp.exists())
        assertTrue(freshTmp.exists())
    }

    @Test
    fun writeLeavesNoTmpAndReadsBack() {
        files.dir.mkdirs()
        files.write(files.dir, "n", PhotoVariant.THUMB, byteArrayOf(9, 8))
        assertContentEquals(byteArrayOf(9, 8), files.readBlob("n", PhotoVariant.THUMB))
        assertEquals(listOf("n.thumb"), files.dir.list()!!.toList())
    }

    @Test
    fun deleteRemovesBothVariants() {
        put("d", 0)
        put("d", 0, "thumb")
        files.delete(listOf("d", "missing"))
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
        assertEquals(AppError.ValidationError.InvalidInput("This photo can't be added."), error)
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
        assertFalse(full.readBytes().toList().windowed(8).any { w -> w.all { it == 11.toByte() } })
        assertContentEquals(ByteArray(40) { 11 }, store.read(stored.fileName, PhotoVariant.FULL))
        assertContentEquals(ByteArray(30) { 22 }, store.read(stored.fileName, PhotoVariant.THUMB))
        store.delete(listOf(stored.fileName))
        assertFalse(full.exists() || thumb.exists())
        assertEquals(null, store.read(stored.fileName, PhotoVariant.FULL))
    }

    @Test
    fun undecodableSourceIsInvalidInput() = runTest {
        val refusing = AndroidPhotoStore(files, cipher, PhotoProcessor { null })
        val error = (refusing.add(ByteArray(3)) as DataResult.Error).throwable
        assertNotNull(error as? AppError.ValidationError.InvalidInput)
    }
}
