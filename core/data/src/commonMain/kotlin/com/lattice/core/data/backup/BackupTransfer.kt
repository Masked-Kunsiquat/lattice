package com.lattice.core.data.backup

import com.lattice.core.data.util.DataResult

/** Where an export is written: the platform wraps its output stream (a SAF document, a file). */
fun interface BackupSink {
    fun write(bytes: ByteArray, offset: Int, length: Int)
}

/** Where an import is read from. [read] fills [buffer] from its start and returns the count, or -1 at the end. */
fun interface BackupSource {
    fun read(buffer: ByteArray): Int
}

/** The result of an export: [photosLeftOut] photos could not be read, so their rows were left out. */
data class ExportReport(val photosLeftOut: Int)

/**
 * A checked import, staged but not applied. [photoCount] is the number of photos it brings.
 * [stagingName] is the folder (under the app's files folder) that holds its encrypted photos, or
 * null when nothing was staged. Pass it to [BackupTransfer.commitImport] or [BackupTransfer.discard].
 */
class PreparedImport(val document: BackupDocument, val photoCount: Int, val stagingName: String?)

/** The rows of every table, as export and import see them. Implemented by [BackupRepository]. */
interface BackupRows {
    suspend fun snapshot(): BackupDocument
    suspend fun replaceAll(doc: BackupDocument): DataResult<Unit>
    suspend fun photoFileNames(): Set<String>
}

/** Export and import of the whole journal with its photos (format 3: a zip). */
interface BackupTransfer {
    /** Streams the export to [sink]. Photos that cannot be read are left out and counted. */
    suspend fun export(sink: BackupSink): DataResult<ExportReport>

    /**
     * Sniffs JSON (`{`) or zip (`PK`), checks the document and stages its photos; changes nothing
     * the app uses. A refused file is an error holding a [BackupFormatException] whose reason is
     * fit to show the user.
     */
    suspend fun prepareImport(source: BackupSource): DataResult<PreparedImport>

    /** Replaces every row and every photo with [prepared]'s. A failure before the swap changes nothing. */
    suspend fun commitImport(prepared: PreparedImport): DataResult<Unit>

    /**
     * Deletes what [prepareImport] staged. Only for a [PreparedImport] that was never committed:
     * it does nothing to the folder a pending swap marker names (an interrupted commit's photos).
     */
    suspend fun discard(prepared: PreparedImport)
}
