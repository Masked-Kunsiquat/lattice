package com.lattice.core.data.photos

import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class AndroidPhotoStoreTest {
    private val root: File = Files.createTempDirectory("store-test").toFile()
    private val files = PhotoFiles(root, FixedAppClock(Instant.parse("2026-12-06T12:00:00Z")))
    private val cipher = PhotoCipher { ByteArray(32) { it.toByte() } }
    private val processor = PhotoProcessor { src -> ProcessedPhoto(src, src, 4, 3) }
    private var pending = false
    private val store = AndroidPhotoStore(files, cipher, processor, awaitReady = {}, hasPendingSwap = { pending })

    @AfterTest fun cleanUp() {
        root.deleteRecursively()
    }

    @Test fun addIsRefusedWhileAnImportSwapIsPending() = runTest {
        pending = true
        val error = assertIs<DataResult.Error>(store.add(byteArrayOf(1, 2, 3)))
        val refused = assertIs<AppError.ValidationError.Refused>(error.throwable)
        assertEquals(InputProblem.PHOTO_CANT_ADD_NOW, refused.problem)
        assertTrue(files.dir.list().orEmpty().isEmpty())

        pending = false
        val stored = assertIs<DataResult.Success<StoredPhoto>>(store.add(byteArrayOf(1, 2, 3))).data
        assertEquals(setOf("${stored.fileName}.img", "${stored.fileName}.thumb"), files.dir.list().orEmpty().toSet())
    }

    @Test fun aSwapThatStartsWhileAPhotoIsProcessedStopsTheWrite() = runTest {
        // The first check passes; an import writes its marker while the photo is being processed.
        val racing = AndroidPhotoStore(
            files,
            cipher,
            PhotoProcessor { src ->
                pending = true
                ProcessedPhoto(src, src, 4, 3)
            },
            awaitReady = {},
            hasPendingSwap = { pending },
        )
        assertIs<DataResult.Error>(racing.add(byteArrayOf(1, 2, 3)))
        assertTrue(!files.dir.exists() || files.dir.list().orEmpty().isEmpty(), "nothing written into photos/")
    }

    /** CodeRabbit on #191: cancelled after the write, before the caller got the name, nobody else could delete the files. */
    @Test fun cancellingWhileTheNameIsOnItsWayBackLeavesNoFile() = runTest {
        val job = launch { store.add(byteArrayOf(1, 2, 3)) }
        runCurrent()
        // The write runs on a real IO thread. Blocking this one keeps its result from being handed back.
        val giveUp = System.nanoTime() + 10_000_000_000
        while (files.dir.list().orEmpty().size < 2 && System.nanoTime() < giveUp) Thread.sleep(5)
        Thread.sleep(200)
        assertEquals(2, files.dir.list().orEmpty().size)
        job.cancel()
        job.join()
        assertEquals(emptyList(), files.dir.list().orEmpty().toList())
    }

    @Test fun aReadWaitsForStartUpRecovery() = runTest {
        val stored = assertIs<DataResult.Success<StoredPhoto>>(store.add(byteArrayOf(1, 2, 3))).data
        // Recovery has moved photos/ aside and puts it back before it reports ready.
        val aside = File(root, "photos-old")
        assertTrue(files.dir.renameTo(aside))
        val recovering = AndroidPhotoStore(
            files,
            cipher,
            processor,
            awaitReady = { assertTrue(aside.renameTo(files.dir)) },
        )
        assertTrue(recovering.read(stored.fileName, PhotoVariant.THUMB)!!.contentEquals(byteArrayOf(1, 2, 3)))
    }

    @Test fun aFileThatCannotBeDecryptedStillExists() = runTest {
        val stored = assertIs<DataResult.Success<StoredPhoto>>(store.add(byteArrayOf(1, 2, 3))).data
        val otherKey = AndroidPhotoStore(files, PhotoCipher { ByteArray(32) { 7 } }, processor)
        assertEquals(null, otherKey.read(stored.fileName, PhotoVariant.THUMB))
        assertTrue(otherKey.exists(stored.fileName))
        assertTrue(!otherKey.exists("00000000-0000-0000-0000-000000000000"))
    }

    @Test fun runningOutOfMemoryIsNotAPermanentRefusal() = runTest {
        // A permanent refusal (PHOTO_CANT_ADD) leaves a Daylio photo out for good; memory may come back.
        val starved = AndroidPhotoStore(files, cipher, PhotoProcessor { throw OutOfMemoryError() }, awaitReady = {})
        val error = assertIs<DataResult.Error>(starved.add(byteArrayOf(1, 2, 3)))
        assertEquals(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD_NOW), error.throwable)
        val encrypting = AndroidPhotoStore(files, PhotoCipher { throw OutOfMemoryError() }, processor, awaitReady = {})
        assertEquals(
            AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD_NOW),
            assertIs<DataResult.Error>(encrypting.add(byteArrayOf(1, 2, 3))).throwable,
        )
        assertTrue(!files.dir.exists() || files.dir.list().orEmpty().isEmpty())
    }

    private val crop = SquareCrop(0.1f, 0.2f, 0.5f)
    private var squared: SquareCrop? = null
    private val squareProcessor = object : PhotoProcessor {
        override fun process(source: ByteArray) = ProcessedPhoto(source, source, 4, 3)
        override fun processSquare(source: ByteArray, crop: SquareCrop): ProcessedPhoto {
            squared = crop
            return ProcessedPhoto(byteArrayOf(5, 5, 5), byteArrayOf(6, 6), 5, 5)
        }
    }
    private val squareStore = AndroidPhotoStore(files, cipher, squareProcessor, awaitReady = {}, hasPendingSwap = { pending })

    @Test fun addSquareStoresTheCroppedPhotoEncrypted() = runTest {
        val stored = assertIs<DataResult.Success<StoredPhoto>>(squareStore.addSquare(byteArrayOf(1, 2, 3), crop)).data
        assertEquals(crop, squared)
        assertEquals(5, stored.width)
        assertEquals(5, stored.height)
        assertEquals(setOf("${stored.fileName}.img", "${stored.fileName}.thumb"), files.dir.list().orEmpty().toSet())
        // On disk it is not the plain bytes; through the store it reads back as the processed ones.
        val blob = files.readBlob(stored.fileName, PhotoVariant.FULL)!!
        assertTrue(!blob.contentEquals(byteArrayOf(5, 5, 5)))
        assertTrue(squareStore.read(stored.fileName, PhotoVariant.FULL)!!.contentEquals(byteArrayOf(5, 5, 5)))
        assertTrue(squareStore.read(stored.fileName, PhotoVariant.THUMB)!!.contentEquals(byteArrayOf(6, 6)))
    }

    @Test fun addSquareRefusesDuringAPendingSwap() = runTest {
        pending = true
        val error = assertIs<DataResult.Error>(squareStore.addSquare(byteArrayOf(1, 2, 3), crop))
        assertEquals(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD_NOW), error.throwable)
        assertTrue(!files.dir.exists() || files.dir.list().orEmpty().isEmpty())
        assertEquals(null, squared)
    }

    @Test fun addSquareRefusesOver50Mb() = runTest {
        val error = assertIs<DataResult.Error>(squareStore.addSquare(ByteArray(50 * 1024 * 1024 + 1), crop))
        assertEquals(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD), error.throwable)
        assertEquals(null, squared)
        assertTrue(!files.dir.exists() || files.dir.list().orEmpty().isEmpty())
    }

    @Test fun aProcessorThatCannotCropRefusesThePhoto() = runTest {
        // The default processSquare refuses, as process does for a photo it cannot take.
        val error = assertIs<DataResult.Error>(store.addSquare(byteArrayOf(1, 2, 3), crop))
        assertEquals(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD), error.throwable)
    }

    @Test fun aSwapThatStartsWhileACropIsProcessedStopsTheWrite() = runTest {
        val racing = AndroidPhotoStore(
            files,
            cipher,
            object : PhotoProcessor {
                override fun process(source: ByteArray) = null
                override fun processSquare(source: ByteArray, crop: SquareCrop): ProcessedPhoto {
                    pending = true
                    return ProcessedPhoto(source, source, 4, 4)
                }
            },
            awaitReady = {},
            hasPendingSwap = { pending },
        )
        assertIs<DataResult.Error>(racing.addSquare(byteArrayOf(1, 2, 3), crop))
        assertTrue(!files.dir.exists() || files.dir.list().orEmpty().isEmpty(), "nothing written into photos/")
    }

    @Test fun thePreviewComesFromTheProcessor() = runTest {
        val previewing = AndroidPhotoStore(
            files,
            cipher,
            object : PhotoProcessor {
                override fun process(source: ByteArray) = null
                override fun preview(source: ByteArray) = PhotoPreview(source, 30, 40)
            },
            awaitReady = {},
            hasPendingSwap = { pending },
        )
        val preview = assertIs<DataResult.Success<PhotoPreview>>(previewing.preview(byteArrayOf(1, 2))).data
        assertEquals(30, preview.width)
        assertEquals(40, preview.height)
        assertTrue(files.dir.list().orEmpty().isEmpty() || !files.dir.exists(), "a preview writes nothing")
        assertIs<DataResult.Error>(store.preview(byteArrayOf(1, 2)))
    }
}
