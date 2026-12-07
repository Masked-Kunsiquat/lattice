package com.lattice.core.data.backup

import com.lattice.core.data.photos.PhotoCipher
import com.lattice.core.data.photos.PhotoFiles
import com.lattice.core.data.photos.PhotoProcessor
import com.lattice.core.data.photos.PhotoSwap
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Format 3 export and import: a zip of `backup.json` and `photos/<file_name>.jpg` (each full image,
 * decrypted). It uses no `android.*` API, so host tests run it against a temp folder.
 *
 * - **Export** streams the zip: the images first, then `backup.json`, whose `photos` list keeps
 *   only the rows whose image was written. A photo that cannot be read is left out and counted.
 * - **Import** ([prepareImport]) streams the input. A JSON file (format 1 or 2 only) stages an
 *   empty folder. A zip renews the photo key if it is unusable ([renewKeyIfUnusable]), then
 *   re-processes each listed image through [processor] (so metadata is stripped and the
 *   thumbnails are rebuilt), encrypts both encodings and writes them to a new
 *   `photos-import-<millis>` folder; the rows take their size from the processing. Nothing the
 *   app uses changes, and any failure deletes the staging folder.
 * - **Commit** ([commitImport]) writes the swap marker, replaces the rows in one transaction,
 *   swaps the staging folder in and removes the marker; [PhotoSwap.recover] finishes or undoes
 *   it at start-up after a crash.
 *
 * Nothing here logs a file name, document content or photo bytes.
 *
 * @param zipCap the most bytes read from a zip import (2 GB; smaller in tests).
 * @param jsonCap the most bytes of JSON read (a JSON file, or `backup.json` in a zip).
 */
class ZipBackupTransfer(
    private val rows: BackupRows,
    private val files: PhotoFiles,
    private val cipher: PhotoCipher,
    private val processor: PhotoProcessor,
    private val renewKeyIfUnusable: () -> Unit,
    private val swap: PhotoSwap,
    private val clock: AppClock,
    private val zipCap: Long = MAX_ZIP_BYTES,
    private val jsonCap: Long = MAX_JSON_BYTES,
) : BackupTransfer {
    private val root: File get() = files.root

    /** One commit at a time: each moves `photos/`. */
    private val commitLock = Mutex()

    override suspend fun export(sink: BackupSink): DataResult<ExportReport> = withContext(Dispatchers.IO) {
        try {
            val doc = rows.snapshot()
            var leftOut = 0
            val kept = ArrayList<PhotoRow>(doc.photos.size)
            ZipOutputStream(SinkStream(sink)).use { zip ->
                for (row in doc.photos) {
                    currentCoroutineContext().ensureActive()
                    val full = files.fileName(row.fileName, PhotoVariant.FULL)
                    val plain = files.readBlob(row.fileName, PhotoVariant.FULL)?.let { cipher.decrypt(it, full) }
                    if (plain == null) {
                        leftOut++
                        continue
                    }
                    zip.putNextEntry(ZipEntry("$PHOTOS_PREFIX${row.fileName}$JPG"))
                    zip.write(plain)
                    zip.closeEntry()
                    kept += row
                }
                zip.putNextEntry(ZipEntry(JSON_ENTRY))
                zip.write(BackupCodec.encode(doc.copy(photos = kept)))
                zip.closeEntry()
            }
            DataResult.Success(ExportReport(photosLeftOut = leftOut))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DataResult.Error(e as? AppError ?: AppError.Unexpected(e))
        }
    }

    override suspend fun prepareImport(source: BackupSource): DataResult<PreparedImport> =
        withContext(Dispatchers.IO) {
            val counted = CappedInputStream(SourceStream(source), zipCap)
            try {
                val input = PushbackInputStream(counted, 2)
                val head = ByteArray(2)
                var n = 0
                while (n < 2) {
                    val r = input.read(head, n, 2 - n)
                    if (r < 0) break
                    n += r
                }
                if (n > 0) input.unread(head, 0, n)
                val isZip = n == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
                DataResult.Success(if (isZip) prepareZip(input) else prepareJson(input))
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupFormatException) {
                DataResult.Error(e)
            } catch (e: Exception) {
                DataResult.Error(
                    when {
                        counted.exceeded -> BackupFormatException(TOO_BIG, e)
                        e is ZipException || e is EOFException -> BackupFormatException(DAMAGED_ZIP, e)
                        e is AppError -> e
                        else -> AppError.Unexpected(e)
                    },
                )
            }
        }

    /** A format 1 or 2 JSON file: the import keeps no photos, so it stages an empty folder. */
    private fun prepareJson(input: InputStream): PreparedImport {
        val bytes = input.readCapped(jsonCap) ?: throw BackupFormatException(TOO_BIG)
        val doc = BackupCodec.decodeStandalone(bytes)
        // Best effort: this import writes no photo, so a key the Keystore cannot make now must
        // not block it. A key that works is left alone.
        try {
            renewKeyIfUnusable()
        } catch (_: Exception) {
        }
        val staging = newStagingDir()
        return PreparedImport(doc, photoCount = 0, stagingName = staging.name)
    }

    private suspend fun prepareZip(input: InputStream): PreparedImport {
        try {
            renewKeyIfUnusable()
        } catch (e: Exception) {
            throw BackupFormatException(KEY_FAILED, e)
        }
        val staging = newStagingDir()
        try {
            return stageZip(ZipInputStream(input), staging)
        } catch (e: Throwable) {
            try {
                PhotoSwap.discard(staging)
            } catch (cleanup: IOException) {
                e.addSuppressed(cleanup) // start-up recovery deletes it
            }
            throw e
        }
    }

    private suspend fun stageZip(zip: ZipInputStream, staging: File): PreparedImport {
        var doc: BackupDocument? = null
        var wanted: Set<String>? = null
        val sizes = HashMap<String, Pair<Int, Int>>() // staged name -> processed width, height
        val unusable = HashSet<String>() // images seen before backup.json that could not be staged
        while (true) {
            val entry = zip.nextEntry ?: break
            currentCoroutineContext().ensureActive()
            val path = entry.name
            if (path == JSON_ENTRY && !entry.isDirectory) {
                if (doc != null) throw BackupFormatException(DAMAGED_ZIP)
                val bytes = zip.readCapped(jsonCap) ?: throw BackupFormatException(TOO_BIG)
                val decoded = BackupCodec.decode(bytes)
                val names = decoded.photos.map { it.fileName }.toSet()
                // Images staged before backup.json that no row lists are dropped now.
                deleteStaged(staging, sizes.keys - names)
                sizes.keys.retainAll(names)
                doc = decoded
                wanted = names
                continue
            }
            val name = PHOTO_ENTRY.matchEntire(path)?.groupValues?.get(1)
                ?.takeUnless { entry.isDirectory }
                ?: throw BackupFormatException(UNEXPECTED_ENTRY)
            if (name in sizes || name in unusable) throw BackupFormatException(DAMAGED_ZIP)
            if (wanted != null && name !in wanted) continue // an image no row lists: ignored
            val processed = zip.readCapped(MAX_IMAGE_BYTES)?.let(::process)
            if (processed == null) {
                // Only an image a row lists must be usable; one before backup.json may be an extra.
                if (wanted != null) throw BackupFormatException(BAD_IMAGE)
                unusable += name
                continue
            }
            files.write(staging, name, PhotoVariant.FULL, cipher.encrypt(processed.full, files.fileName(name, PhotoVariant.FULL)))
            files.write(staging, name, PhotoVariant.THUMB, cipher.encrypt(processed.thumb, files.fileName(name, PhotoVariant.THUMB)))
            sizes[name] = processed.width to processed.height
        }
        val document = doc ?: throw BackupFormatException(NO_JSON)
        val photos = document.photos.map { row ->
            val size = sizes[row.fileName]
                ?: throw BackupFormatException(if (row.fileName in unusable) BAD_IMAGE else MISSING_IMAGE)
            row.copy(width = size.first, height = size.second)
        }
        return PreparedImport(document.copy(photos = photos), photoCount = photos.size, stagingName = staging.name)
    }

    private fun process(source: ByteArray) =
        try {
            processor.process(source)
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            null
        }

    private fun deleteStaged(staging: File, names: Collection<String>) {
        for (name in names) {
            for (variant in PhotoVariant.entries) {
                val file = File(staging, files.fileName(name, variant))
                if (!file.delete() && file.exists()) throw IOException("Could not delete a staged photo")
            }
        }
    }

    private fun newStagingDir(): File {
        val base = PhotoSwap.STAGING_PREFIX + clock.now().toEpochMilliseconds()
        var dir = File(root, base)
        var n = 1
        while (dir.exists()) dir = File(root, "$base-${n++}")
        if (!dir.mkdirs()) throw IOException("Could not make the import folder")
        return dir
    }

    override suspend fun commitImport(prepared: PreparedImport): DataResult<Unit> = withContext(Dispatchers.IO) {
        commitLock.withLock { commit(prepared) }
    }

    private suspend fun commit(prepared: PreparedImport): DataResult<Unit> {
        val staging = try {
            prepared.stagingName?.let { name ->
                require(PhotoSwap.isStagingName(name)) { "Not a staging folder name" }
                File(root, name).also { check(it.isDirectory) { "The staged import is gone" } }
            } ?: newStagingDir() // nothing staged: the import keeps no photos
        } catch (e: Exception) {
            return DataResult.Error(AppError.Unexpected(e))
        }
        try {
            swap.writeMarker(staging.name)
        } catch (e: Exception) {
            discardQuietly(staging)
            return DataResult.Error(AppError.Unexpected(e))
        }

        val replaced = try {
            rows.replaceAll(prepared.document)
        } catch (e: Throwable) {
            // Cancelled or crashed inside replaceAll: it may or may not have committed. The rows'
            // names decide, exactly as start-up recovery would.
            withContext(NonCancellable) {
                try {
                    swap.resolveMarker()
                } catch (_: Exception) {
                    // the marker stays; start-up recovery finishes it
                }
            }
            if (e is CancellationException) throw e
            return DataResult.Error(e as? AppError ?: AppError.Unexpected(e))
        }
        if (replaced is DataResult.Error) {
            // The transaction rolled back: the old rows and photos stay.
            try {
                PhotoSwap.discard(staging)
                swap.clearMarker()
            } catch (_: IOException) {
                // start-up recovery: the rows still name the old photos, so it undoes the import
            }
            return replaced
        }

        // The rows are replaced. Finish even if cancelled: the rows now name the staged photos.
        withContext(NonCancellable) {
            try {
                swap.swap(staging)
                swap.clearMarker()
            } catch (_: IOException) {
                try {
                    swap.resolveMarker()
                } catch (_: Exception) {
                    // the marker stays; start-up recovery finishes the swap
                }
            }
        }
        return DataResult.Success(Unit)
    }

    override suspend fun discard(prepared: PreparedImport) {
        val name = prepared.stagingName ?: return
        if (!PhotoSwap.isStagingName(name)) return
        withContext(Dispatchers.IO) { discardQuietly(File(root, name)) }
    }

    private fun discardQuietly(dir: File) {
        try {
            PhotoSwap.discard(dir)
        } catch (_: IOException) {
            // start-up recovery deletes leftover staging folders
        }
    }

    companion object {
        /** The most bytes read from a zip import. */
        const val MAX_ZIP_BYTES: Long = 2L * 1024 * 1024 * 1024

        /** The most bytes of JSON read: a JSON import, or `backup.json` in a zip. */
        const val MAX_JSON_BYTES: Long = 64L * 1024 * 1024

        /** An image entry larger than this is refused; [PhotoProcessor] refuses such a source anyway. */
        private const val MAX_IMAGE_BYTES: Long = 50L * 1024 * 1024

        private const val JSON_ENTRY = "backup.json"
        private const val PHOTOS_PREFIX = "photos/"
        private const val JPG = ".jpg"
        private val PHOTO_ENTRY =
            Regex("photos/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\\.jpg")

        private const val TOO_BIG = "This file is too large to be a Lattice export."
        private const val DAMAGED_ZIP = "This zip file is damaged, so it can't be imported."
        private const val NO_JSON = "This zip has no backup.json, so it isn't a Lattice export."
        private const val UNEXPECTED_ENTRY = "This zip holds files a Lattice export never has, so it can't be imported."
        private const val MISSING_IMAGE = "This Lattice export is missing one of its photos, so it can't be imported."
        private const val BAD_IMAGE = "One of the photos in this export can't be read, so it can't be imported."
        private const val KEY_FAILED = "Lattice couldn't prepare its photo key, so the import can't continue."
    }
}

/** Reads up to [cap] bytes to the end; null if there are more. */
private fun InputStream.readCapped(cap: Long): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(BUFFER_SIZE)
    var total = 0L
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        total += n
        if (total > cap) return null
        out.write(buffer, 0, n)
    }
}

private const val BUFFER_SIZE = 64 * 1024

/** A [BackupSource] as an [InputStream]. */
private class SourceStream(private val source: BackupSource) : InputStream() {
    private var scratch = ByteArray(0)

    override fun read(): Int {
        val one = ByteArray(1)
        while (true) {
            val n = source.read(one)
            if (n < 0) return -1
            if (n == 1) return one[0].toInt() and 0xFF
        }
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (off == 0 && len == b.size) return source.read(b)
        if (scratch.size != len) scratch = ByteArray(len)
        val n = source.read(scratch)
        if (n > 0) System.arraycopy(scratch, 0, b, off, n)
        return n
    }
}

/** Counts the bytes read and throws once more than [cap] have been read ([exceeded] is then true). */
private class CappedInputStream(private val input: InputStream, private val cap: Long) : InputStream() {
    private var count = 0L
    var exceeded = false
        private set

    private fun add(n: Int) {
        if (n <= 0) return
        count += n
        if (count > cap) {
            exceeded = true
            throw IOException("The import is over its size cap")
        }
    }

    override fun read(): Int = input.read().also { if (it >= 0) add(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { add(it) }

    override fun close() = input.close()
}

/** A [BackupSink] as an [OutputStream]. Closing it does not close the sink. */
private class SinkStream(private val sink: BackupSink) : OutputStream() {
    override fun write(b: Int) = sink.write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(b: ByteArray, off: Int, len: Int) = sink.write(b, off, len)
}
