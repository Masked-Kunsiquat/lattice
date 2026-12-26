package com.lattice.core.data.backup

import com.lattice.core.data.backup.lock.BackupLocks
import com.lattice.core.data.util.DataResult

/** Where an export is written: the platform wraps its output stream (a SAF document, a file). */
fun interface BackupSink {
    fun write(bytes: ByteArray, offset: Int, length: Int)
}

/** Where an import is read from. [read] fills [buffer] from its start and returns the count, or -1 at the end. */
fun interface BackupSource {
    fun read(buffer: ByteArray): Int
}

/** Which part of a backup is over its cap. */
enum class BackupPart { ZIP, JSON }

/**
 * A backup larger than an import accepts: [part] is over its cap (the zip 2 GB, `backup.json`
 * 64 MB). Retrying cannot help.
 */
class BackupTooLargeException(val part: BackupPart) : Exception("${part.name} over the size cap")

/** The result of an export: [photosLeftOut] photos could not be read, so their rows were left out. */
data class ExportReport(val photosLeftOut: Int, val encrypted: Boolean = false)

/** Whether an export is encrypted. */
enum class ExportForm {
    /** Encrypted if that is set up (#195), or it fails: it never falls back to a readable file. */
    AS_SET,

    /** Readable by anyone, because the owner asked for that. */
    PLAIN,
}

/**
 * A checked import, staged but not applied. [photoCount] is the number of photos it brings, entries' and people's.
 * [stagingName] is the folder (under the app's files folder) that holds its encrypted photos, or
 * null when nothing was staged. Pass it to [BackupTransfer.commitImport] or [BackupTransfer.discard].
 * [locks] are those of an encrypted backup, else null: a phone where encryption is not set up takes them over.
 */
class PreparedImport(val document: BackupDocument, val photoCount: Int, val stagingName: String?, val locks: BackupLocks? = null)

/** The rows of every table, as export and import see them. Implemented by [BackupRepository]. */
interface BackupRows {
    suspend fun snapshot(): BackupDocument
    suspend fun replaceAll(doc: BackupDocument): DataResult<Unit>
    suspend fun photoFileNames(): Set<String>
}

/** Export and import of the whole journal with its photos (a zip). */
interface BackupTransfer {
    /**
     * Streams the export to [sink]. Photos that cannot be read are left out and counted. An export
     * an import would refuse as too large fails with [BackupTooLargeException], one that should be
     * encrypted and can't be with [EncryptionUnreadableException]. Without [photos] it holds everything
     * else, and none count as left out.
     */
    suspend fun export(form: ExportForm = ExportForm.AS_SET, photos: Boolean = true, sink: BackupSink): DataResult<ExportReport>

    /**
     * Accepts only a zip (`PK`), checks the document and stages its photos; changes nothing
     * the app uses. A refused file is an error holding a [BackupFormatException]; its
     * [BackupProblem] code is worded by the screen (settings' `ProblemText.kt`).
     *
     * An encrypted backup needs [secret], its password or recovery code: without one it is refused with
     * [BackupProblem.LOCKED], with another's with [BackupProblem.WRONG_SECRET]. Call it again on the file, opened anew.
     */
    suspend fun prepareImport(source: BackupSource, secret: String? = null): DataResult<PreparedImport>

    /**
     * Replaces every row and every photo with [prepared]'s. Success means the rows were replaced,
     * so the caller must restart the app. The photos are in place now, or start-up recovery tries
     * to put them in place; while it cannot, the swap stays pending (photos cannot be added and an
     * export fails) and the app says so. An error means the rows were not replaced (or that could not be proven, for
     * an import that brings no photos) and the current photos are kept.
     */
    suspend fun commitImport(prepared: PreparedImport): DataResult<Unit>

    /**
     * Deletes what [prepareImport] staged. Only for a [PreparedImport] that was never committed:
     * it does nothing to the folder a pending swap marker names (an interrupted commit's photos).
     */
    suspend fun discard(prepared: PreparedImport)
}
