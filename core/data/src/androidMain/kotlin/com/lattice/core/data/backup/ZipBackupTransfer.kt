package com.lattice.core.data.backup

import com.lattice.core.data.backup.lock.BackupKey
import com.lattice.core.data.backup.lock.BackupLock
import com.lattice.core.data.backup.lock.BackupLocks
import com.lattice.core.data.backup.lock.ExportLocks
import com.lattice.core.data.backup.lock.LockedBackup
import com.lattice.core.data.backup.lock.Unlocking
import com.lattice.core.data.photos.BitmapPhotoProcessor
import com.lattice.core.data.photos.PhotoCipher
import com.lattice.core.data.photos.PhotoFiles
import com.lattice.core.data.photos.PhotoProcessor
import com.lattice.core.data.photos.PhotoSwap
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Export and import (format [BACKUP_FORMAT_VERSION]): a zip of `backup.json` and `photos/<file_name>.jpg` (each full image,
 * decrypted; entries' and people's photos alike). It uses no `android.*` API, so host tests run it against a temp folder.
 *
 * - **Export** streams the zip: the images first, then `backup.json`, whose `photos` and
 *   `personPhotos` lists keep only the rows whose image was written. A photo that cannot be read
 *   is left out and counted.
 *   It runs under the commit lock, finishes a pending swap first (an error if it cannot), and
 *   fails with [BackupTooLargeException] once the zip passes [zipCap] or `backup.json` passes
 *   [jsonCap]: an import would refuse that file.
 * - **Import** ([prepareImport]) streams the input, which must be a zip: anything else is refused
 *   with [BackupProblem.NOT_A_ZIP] and nothing is staged. It first makes sure there is a photo key ([renewKeyIfUnusable]: only a
 *   missing key is replaced; a key that fails to unlock is an error), then re-processes each
 *   listed image (of either list) through [processor] (so metadata is stripped and the thumbnails are rebuilt),
 *   encrypts both encodings and writes them to a new `photos-import-<millis>` folder under a
 *   fresh random name; the rows take that name and their size from the processing. Nothing the
 *   app uses changes, and any failure deletes the staging folder.
 * - **Commit** ([commitImport]) writes the swap marker, replaces the rows in one transaction,
 *   swaps the staging folder in and removes the marker; after a crash or a failed swap,
 *   [PhotoSwap.recover] tries to finish or undo it at start-up, and while it cannot the swap
 *   stays pending ([PhotoSwap.hasPendingSwap]) and the app says so. The fresh names make the decision sound: a staged name is in
 *   the rows only if this import's transaction committed.
 *
 * - **Encryption** (#195): when it is set up, what is written goes through [LockedBackup]. An encrypted
 *   file is opened with its password or code and then treated exactly as an ordinary one.
 *
 * Nothing here logs a file name, document content or photo bytes.
 *
 * @param awaitReady suspends until start-up recovery has finished (`PhotoMaintenance.awaitReady`);
 *   [export], [prepareImport] and [commitImport] call it first.
 * @param zipCap the most bytes read from a zip import (2 GB; smaller in tests).
 * @param jsonCap the most bytes of `backup.json` read.
 */
class ZipBackupTransfer(
    private val rows: BackupRows,
    private val files: PhotoFiles,
    private val cipher: PhotoCipher,
    private val processor: PhotoProcessor,
    private val renewKeyIfUnusable: () -> Unit,
    private val swap: PhotoSwap,
    private val clock: AppClock,
    private val awaitReady: suspend () -> Unit,
    private val locks: ExportLocks,
    private val lock: BackupLock = BackupLock(),
    private val zipCap: Long = MAX_ZIP_BYTES,
    private val jsonCap: Long = MAX_JSON_BYTES,
    private val imageCap: Long = MAX_IMAGE_BYTES,
) : BackupTransfer {
    private val root: File get() = files.root

    /** One commit at a time: each moves `photos/`. */
    private val commitLock = Mutex()

    override suspend fun export(form: ExportForm, photos: Boolean, sink: BackupSink): DataResult<ExportReport> = withContext(Dispatchers.IO) {
        awaitReady()
        // Under the commit lock: a commit must not swap photos/ between the snapshot and the reads.
        commitLock.withLock { exportLocked(sink, form, photos) }
    }

    private suspend fun exportLocked(sink: BackupSink, form: ExportForm, photos: Boolean): DataResult<ExportReport> {
        // A committed import whose swap is still pending has rows naming photos not yet in
        // photos/: finish it first, or the backup would leave those photos out.
        if (swap.hasMarker()) {
            try {
                withContext(NonCancellable) { swap.resolveMarker() }
            } catch (_: Exception) {
                // checked just below
            }
        }
        // Also a committed staging folder whose marker was lost and that recovery could not move.
        if (swap.hasPendingSwap()) return DataResult.Error(AppError.Unexpected(BackupFormatException(BackupProblem.SWAP_PENDING)))
        // Asked before the first byte: what can't be encrypted as set is not written at all.
        val encryptWith = if (form == ExportForm.PLAIN) {
            null
        } else {
            try {
                locks.current()
            } catch (e: EncryptionUnreadableException) {
                return DataResult.Error(e)
            }
        }
        val file = BufferedOutputStream(SinkStream(sink), BUFFER_SIZE)
        var jsonTooBig = false
        // What an import unpacks: the stored photos plus the raw backup.json, held to the same cap.
        var unpacked = 0L
        var out: CappedOutputStream? = null
        return try {
            // The cap is on the ordinary backup, encrypted or not: that is what an import holds to it.
            val capped = CappedOutputStream(if (encryptWith == null) file else LockedBackup.write(file, encryptWith), zipCap).also { out = it }
            val doc = rows.snapshot().let { if (photos) it else it.copy(photos = emptyList(), personPhotos = emptyList()) }
            var leftOut = 0
            val kept = HashSet<String>()
            ZipOutputStream(BufferedOutputStream(capped, BUFFER_SIZE)).use { zip ->
                // Entries' photos and people's alike: the names are unique across both lists.
                for (name in doc.photos.map { it.fileName } + doc.personPhotos.map { it.fileName }) {
                    currentCoroutineContext().ensureActive()
                    val full = files.fileName(name, PhotoVariant.FULL)
                    val plain = files.readBlob(name, PhotoVariant.FULL)?.let { cipher.decrypt(it, full) }
                    if (plain == null) {
                        leftOut++
                        continue
                    }
                    // JPEG does not deflate: store it, which needs the size and CRC up front.
                    val crc = CRC32().apply { update(plain) }
                    zip.putNextEntry(
                        ZipEntry("$PHOTOS_PREFIX$name$JPG").apply {
                            method = ZipEntry.STORED
                            size = plain.size.toLong()
                            compressedSize = plain.size.toLong()
                            this.crc = crc.value
                        },
                    )
                    unpacked += plain.size
                    if (unpacked > zipCap) throw BackupTooLargeException(BackupPart.ZIP)
                    zip.write(plain)
                    zip.closeEntry()
                    kept += name
                }
                val json = BackupCodec.encode(
                    doc.copy(
                        photos = doc.photos.filter { it.fileName in kept },
                        personPhotos = doc.personPhotos.filter { it.fileName in kept },
                    ),
                )
                // An import refuses a backup.json over its cap: such a backup could never be restored.
                if (json.size > jsonCap) {
                    jsonTooBig = true
                    throw BackupTooLargeException(BackupPart.JSON)
                }
                // An import also holds photos plus the raw JSON to the zip cap (the JSON deflates,
                // so the zip alone can fit when they don't).
                if (unpacked + json.size > zipCap) throw BackupTooLargeException(BackupPart.ZIP)
                zip.putNextEntry(ZipEntry(JSON_ENTRY))
                zip.write(json)
                zip.closeEntry()
            }
            DataResult.Success(ExportReport(photosLeftOut = leftOut, encrypted = encryptWith != null))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DataResult.Error(
                when {
                    jsonTooBig -> BackupTooLargeException(BackupPart.JSON)
                    e is BackupTooLargeException -> e
                    out?.exceeded == true -> BackupTooLargeException(BackupPart.ZIP)
                    e is AppError -> e
                    else -> AppError.Unexpected(e)
                },
            )
        }
    }

    override suspend fun prepareImport(source: BackupSource, secret: String?): DataResult<PreparedImport> =
        withContext(Dispatchers.IO) {
            awaitReady() // start-up recovery first: nothing may stage beside an unresolved swap
            val file = SourceStream(source).buffered(BUFFER_SIZE)
            var counted = CappedInputStream(file, zipCap)
            try {
                if (LockedBackup.isLocked(file)) {
                    val backup = LockedBackup.read(CappedInputStream(file, zipCap + LOCKED_EXTRA).also { counted = it })
                    val key = keyOf(backup, secret)
                    return@withContext DataResult.Success(prepareLocked(backup, key) { counted = it })
                }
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
                if (!isZip) throw BackupFormatException(BackupProblem.NOT_A_ZIP)
                DataResult.Success(prepareZip(input))
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupFormatException) {
                DataResult.Error(e)
            } catch (e: Exception) {
                DataResult.Error(
                    when {
                        counted.exceeded -> BackupFormatException(BackupProblem.TOO_BIG, cause = e)
                        e is ZipException || e is EOFException -> BackupFormatException(BackupProblem.DAMAGED_ZIP, cause = e)
                        e is AppError -> e
                        else -> AppError.Unexpected(e)
                    },
                )
            }
        }

    /** The key of an encrypted [backup], or the reason [secret] does not give it. */
    private fun keyOf(backup: LockedBackup, secret: String?): BackupKey {
        if (secret == null) throw BackupFormatException(BackupProblem.LOCKED)
        return when (val opened = lock.open(backup.password, backup.recoveryCode, secret)) {
            is Unlocking.Opened -> opened.key
            Unlocking.Wrong -> throw BackupFormatException(BackupProblem.WRONG_SECRET)
            Unlocking.NotEnoughMemory -> throw BackupFormatException(BackupProblem.NOT_ENOUGH_MEMORY)
        }
    }

    /**
     * [prepareZip] on what is inside an encrypted [backup], with every check an ordinary one gets.
     * [onInside] is given the counter that holds the inside to the cap.
     */
    private suspend fun prepareLocked(backup: LockedBackup, key: BackupKey, onInside: (CappedInputStream) -> Unit): PreparedImport {
        var staged: PreparedImport? = null
        try {
            val prepared = backup.open(key) { inside ->
                prepareZip(CappedInputStream(inside, zipCap).also(onInside)).also { staged = it }
            }
            val locks = BackupLocks(key.publicHalf, backup.password, backup.recoveryCode)
            return PreparedImport(prepared.document, prepared.photoCount, prepared.stagingName, locks)
        } catch (e: Throwable) {
            // Everything inside was fine and only then the file turned out to be cut short: nothing of it may stay.
            staged?.stagingName?.let { discardQuietly(File(root, it)) }
            throw e
        }
    }

    private suspend fun prepareZip(input: InputStream): PreparedImport {
        try {
            renewKeyIfUnusable()
        } catch (e: Exception) {
            throw BackupFormatException(BackupProblem.KEY_FAILED, cause = e)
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

    /**
     * Stages each listed image under a FRESH random name (never the backup's name) and rewrites
     * the rows to it. A staged name then appears in the database only if this import's
     * transaction commits, which is what [PhotoSwap] decides recovery by.
     */
    @OptIn(ExperimentalUuidApi::class)
    private suspend fun stageZip(zip: ZipInputStream, staging: File): PreparedImport {
        var doc: BackupDocument? = null
        var wanted: Set<String>? = null
        val sizes = HashMap<String, Pair<Int, Int>>() // backup name -> processed width, height
        val fresh = HashMap<String, String>() // backup name -> staged (fresh) name
        val unusable = HashSet<String>() // images seen before backup.json that could not be staged
        // Bytes unpacked so far: held to the file cap, as real exports store their images uncompressed
        // and a few small, highly compressed entries must not unpack to far more (alert #1).
        var unpacked = 0L
        fun unpacked(bytes: ByteArray): ByteArray {
            unpacked += bytes.size
            if (unpacked > zipCap) throw BackupFormatException(BackupProblem.TOO_BIG)
            return bytes
        }
        while (true) {
            val entry = try {
                zip.nextEntry
            } catch (e: IllegalArgumentException) {
                // ZipInputStream's answer to a malformed entry name.
                throw BackupFormatException(BackupProblem.DAMAGED_ZIP, cause = e)
            } ?: break
            currentCoroutineContext().ensureActive()
            val path = entry.name
            if (path == JSON_ENTRY && !entry.isDirectory) {
                if (doc != null) throw BackupFormatException(BackupProblem.DAMAGED_ZIP)
                val bytes = unpacked(zip.readCapped(jsonCap) ?: throw BackupFormatException(BackupProblem.TOO_BIG))
                val decoded = BackupCodec.decode(bytes)
                val names = (decoded.photos.map { it.fileName } + decoded.personPhotos.map { it.fileName }).toSet()
                // Images staged before backup.json that no row lists are dropped now.
                deleteStaged(staging, (sizes.keys - names).map { fresh.getValue(it) })
                sizes.keys.retainAll(names)
                fresh.keys.retainAll(names)
                doc = decoded
                wanted = names
                continue
            }
            val name = PHOTO_ENTRY.matchEntire(path)?.groupValues?.get(1)
                ?.takeUnless { entry.isDirectory }
                ?: throw BackupFormatException(BackupProblem.UNEXPECTED_ENTRY)
            if (name in sizes || name in unusable) throw BackupFormatException(BackupProblem.DAMAGED_ZIP)
            // Every image is read here, with the cap, and over it the import is refused: an entry left
            // unread would be inflated in full, uncapped, by the next nextEntry (code scanning alert #1).
            val bytes = unpacked(zip.readCapped(imageCap) ?: throw BackupFormatException(BackupProblem.IMAGE_TOO_LARGE))
            if (wanted != null && name !in wanted) continue // an image no row lists: ignored
            val processed = process(bytes)
            if (processed == null) {
                // Only an image a row lists must be usable; one before backup.json may be an extra.
                if (wanted != null) throw BackupFormatException(BackupProblem.BAD_IMAGE)
                unusable += name
                continue
            }
            val staged = Uuid.random().toString()
            files.write(staging, staged, PhotoVariant.FULL, cipher.encrypt(processed.full, files.fileName(staged, PhotoVariant.FULL)))
            files.write(staging, staged, PhotoVariant.THUMB, cipher.encrypt(processed.thumb, files.fileName(staged, PhotoVariant.THUMB)))
            fresh[name] = staged
            sizes[name] = processed.width to processed.height
        }
        val document = doc ?: throw BackupFormatException(BackupProblem.NO_JSON)
        fun sizeOf(name: String) = sizes[name]
            ?: throw BackupFormatException(if (name in unusable) BackupProblem.BAD_IMAGE else BackupProblem.MISSING_IMAGE)
        val photos = document.photos.map { row ->
            val size = sizeOf(row.fileName)
            row.copy(fileName = fresh.getValue(row.fileName), width = size.first, height = size.second)
        }
        val personPhotos = document.personPhotos.map { row ->
            val size = sizeOf(row.fileName)
            val staged = fresh.getValue(row.fileName)
            if (size.first == size.second && size.first <= BitmapPhotoProcessor.SQUARE_EDGE) {
                row.copy(fileName = staged, width = size.first, height = size.second)
            } else {
                stageSquare(staging, staged, size).let { (name, edge) -> row.copy(fileName = name, width = edge, height = edge) }
            }
        }
        return PreparedImport(
            document.copy(photos = photos, personPhotos = personPhotos),
            photoCount = photos.size + personPhotos.size,
            stagingName = staging.name,
        )
    }

    /**
     * A person's photo is a square of at most 1024 px. Lattice writes no other, but an edited file
     * may hold one: its middle square is staged in its place. Returns the new name and its edge.
     */
    @OptIn(ExperimentalUuidApi::class)
    private fun stageSquare(staging: File, staged: String, size: Pair<Int, Int>): Pair<String, Int> {
        val (width, height) = size
        val side = minOf(width, height).toFloat()
        val middle = SquareCrop(left = (width - side) / 2 / width, top = (height - side) / 2 / height, side = 1f)
        val full = files.fileName(staged, PhotoVariant.FULL)
        val square = cipher.decrypt(File(staging, full).readBytes(), full)?.let { plain ->
            try {
                processor.processSquare(plain, middle)
            } catch (e: OutOfMemoryError) {
                null
            } catch (e: Exception) {
                null
            }
        } ?: throw BackupFormatException(BackupProblem.BAD_IMAGE)
        val name = Uuid.random().toString()
        files.write(staging, name, PhotoVariant.FULL, cipher.encrypt(square.full, files.fileName(name, PhotoVariant.FULL)))
        files.write(staging, name, PhotoVariant.THUMB, cipher.encrypt(square.thumb, files.fileName(name, PhotoVariant.THUMB)))
        deleteStaged(staging, listOf(staged))
        return name to square.width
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
        awaitReady()
        val result = commitLock.withLock {
            // First, and under the lock: an export between the two would write the restored journal readable.
            // If the locks can't be kept, nothing is replaced.
            val undo = try {
                prepared.locks?.let { locks.adopt(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withLock null to e
            }
            commit(prepared).also { if (it is DataResult.Error) undo?.invoke() } to null
        }
        val (committed, notKept) = result
        if (notKept != null) discard(prepared) // takes the lock itself
        committed ?: DataResult.Error(notKept as? AppError ?: AppError.Unexpected(notKept))
    }

    private suspend fun commit(prepared: PreparedImport): DataResult<Unit> {
        // An earlier commit whose swap failed left its marker: finish or undo it first. A marker
        // that is still there must not be overwritten, or that import's staging folder would
        // lose its only record and start-up recovery would delete it.
        try {
            withContext(NonCancellable) { swap.resolveMarker() }
        } catch (_: Exception) {
            // checked just below
        }
        if (swap.hasMarker()) {
            // Never the folder the marker names: committed rows may name its photos (a retry of
            // the same import after an error that kept the marker).
            val marked = swap.markedStagingName()
            prepared.stagingName
                ?.takeIf { PhotoSwap.isStagingName(it) && marked != null && it != marked }
                ?.let { discardQuietly(File(root, it)) }
            return DataResult.Error(AppError.Unexpected(IllegalStateException("An earlier import is not finished")))
        }
        // Start-up recovery left something unresolved (a stuck photos-old, or committed staging it
        // could not install): a new swap would discard photos-old without keepRowFiles. Refuse;
        // the next start retries recovery. This import's own staging has no sentinel yet.
        if (swap.hasPendingSwap()) {
            // This import's own staging, if no commit ever started with it, is deleted: the caller
            // has already let go of it. Never a folder the marker names or one with the sentinel.
            val marked = swap.markedStagingName()
            prepared.stagingName
                ?.takeIf { PhotoSwap.isStagingName(it) && it != marked && !swap.isCommitting(File(root, it)) }
                ?.let { discardQuietly(File(root, it)) }
            return DataResult.Error(AppError.Unexpected(BackupFormatException(BackupProblem.SWAP_PENDING)))
        }

        val staging = try {
            prepared.stagingName?.let { name ->
                require(PhotoSwap.isStagingName(name)) { "Not a staging folder name" }
                File(root, name).also { check(it.isDirectory) { "The staged import is gone" } }
            } ?: newStagingDir() // nothing staged: the import keeps no photos
        } catch (e: Exception) {
            return DataResult.Error(AppError.Unexpected(e))
        }
        val incoming = swap.stagedNames(staging)
        try {
            swap.markCommitting(staging)
            swap.writeMarker(staging.name)
        } catch (e: Exception) {
            discardQuietly(staging)
            return DataResult.Error(AppError.Unexpected(e))
        }

        val replaced: DataResult<Unit> = try {
            rows.replaceAll(prepared.document)
        } catch (e: Throwable) {
            DataResult.Error(e)
        }
        if (replaced is DataResult.Success) {
            // The rows are replaced. Finish even if cancelled: the rows now name the staged photos.
            withContext(NonCancellable) {
                try {
                    swap.swap(staging)
                    swap.clearMarker()
                } catch (_: Exception) {
                    // The marker stays: the next commit or start-up recovery finishes the swap.
                }
            }
            return DataResult.Success(Unit)
        }

        // An error, or a throw (cancellation included): the transaction may still have committed
        // (an exception after the commit is reported the same way). The staged names are fresh,
        // so the rows holding any of them proves it committed, exactly as start-up recovery decides.
        val failure = (replaced as DataResult.Error).throwable
        val committed = withContext(NonCancellable) {
            val resolution = try {
                swap.resolveMarker()
            } catch (_: Exception) {
                null // the marker stays; the next commit or start-up recovery resolves it
            }
            // Asked again even if the swap failed: committed rows are a success whether the folder
            // moved now or is moved by start-up recovery (the marker is kept for it).
            val rowsNow = try {
                rows.photoFileNames()
            } catch (_: Exception) {
                null
            }
            val byNames = if (rowsNow != null) {
                PhotoSwap.isCommitted(incoming, rowsNow)
            } else {
                resolution == PhotoSwap.Resolution.FINISHED && incoming.isNotEmpty()
            }
            // An import without photos leaves no staged name to find: compare the rows themselves.
            // Equal rows mean the transaction committed (or the journal already held exactly
            // this, which is the same outcome). The old photo files are then orphans the sweep removes.
            byNames || try {
                importApplied(rows.snapshot(), prepared.document)
            } catch (_: Exception) {
                false
            }
        }
        if (failure is CancellationException) throw failure
        if (committed) return DataResult.Success(Unit)
        return DataResult.Error(failure as? AppError ?: AppError.Unexpected(failure))
    }

    override suspend fun discard(prepared: PreparedImport) {
        val name = prepared.stagingName ?: return
        if (!PhotoSwap.isStagingName(name)) return
        withContext(Dispatchers.IO) {
            commitLock.withLock {
                // A pending marker's folder belongs to recovery, not to this caller.
                if (swap.hasMarker() && swap.markedStagingName().let { it == null || it == name }) return@withLock
                discardQuietly(File(root, name))
            }
        }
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

        /** The most bytes of `backup.json` read. */
        const val MAX_JSON_BYTES: Long = 64L * 1024 * 1024

        /** An image entry larger than this is refused; [PhotoProcessor] refuses such a source anyway. */
        const val MAX_IMAGE_BYTES: Long = 50L * 1024 * 1024

        /** More than encrypting ever adds to a file: 16 bytes for each 64 KB, and the locks. */
        private const val LOCKED_EXTRA = MAX_ZIP_BYTES / 2048

        private const val JSON_ENTRY = "backup.json"
        private const val PHOTOS_PREFIX = "photos/"
        private const val JPG = ".jpg"
        private val PHOTO_ENTRY =
            Regex("photos/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\\.jpg")
    }
}

/** Reads up to [cap] bytes to the end; null if there are more. Stops when the caller is cancelled. */
private suspend fun InputStream.readCapped(cap: Long): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(BUFFER_SIZE)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        total += n
        if (total > cap) return null
        out.write(buffer, 0, n)
    }
}

private const val BUFFER_SIZE = 64 * 1024

private class SinkStream(private val sink: BackupSink) : OutputStream() {
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) = sink.write(b, off, len)
}

/**
 * Passes on to [out] at most [cap] bytes. For the write that would take the total past it, it writes
 * nothing more and throws ([exceeded] is then true): an import would refuse the file.
 */
private class CappedOutputStream(out: OutputStream, private val cap: Long) : FilterOutputStream(out) {
    private var count = 0L
    var exceeded = false
        private set

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (exceeded || count + len > cap) {
            exceeded = true
            throw IOException("The export is over the import's size cap")
        }
        count += len
        out.write(b, off, len)
    }
}
