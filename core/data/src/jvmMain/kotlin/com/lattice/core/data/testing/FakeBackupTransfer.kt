package com.lattice.core.data.testing

import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.ExportForm
import com.lattice.core.data.backup.ExportReport
import com.lattice.core.data.backup.PreparedImport
import com.lattice.core.data.util.DataResult

/**
 * A [BackupTransfer] with scripted results. [export] writes [exportBytes] to the sink and
 * returns [exportResult]; [prepareImport] reads the whole source into [importedBytes] and
 * returns [prepareResult]; [commitImport] and [discard] record the import they were given.
 * [commitImport] first waits for [commitGate] when one is set.
 * [discard] first waits for [discardGate] when one is set, then throws [discardFailure] when one is set.
 */
class FakeBackupTransfer : BackupTransfer {
    var exportBytes: ByteArray = "export".encodeToByteArray()
    var exportResult: DataResult<ExportReport> = DataResult.Success(ExportReport(photosLeftOut = 0))
    var prepareResult: DataResult<PreparedImport>? = null
    var commitResult: DataResult<Unit> = DataResult.Success(Unit)
    var commitGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    var discardGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    var discardFailure: Throwable? = null

    var exports = 0
        private set
    var importedBytes: ByteArray? = null
        private set
    val exportedForms = mutableListOf<ExportForm>()

    /** What each [prepareImport] was given, null included. */
    val secrets = mutableListOf<String?>()
    val committed = mutableListOf<PreparedImport>()
    val discarded = mutableListOf<PreparedImport>()

    override suspend fun export(form: ExportForm, photos: Boolean, sink: BackupSink): DataResult<ExportReport> {
        exports++
        exportedForms += form
        if (exportResult is DataResult.Success) sink.write(exportBytes, 0, exportBytes.size)
        return exportResult
    }

    override suspend fun prepareImport(source: BackupSource, secret: String?): DataResult<PreparedImport> {
        secrets += secret
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = source.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        importedBytes = out.toByteArray()
        return checkNotNull(prepareResult) { "Set prepareResult first" }
    }

    override suspend fun commitImport(prepared: PreparedImport): DataResult<Unit> {
        committed += prepared
        commitGate?.await()
        return commitResult
    }

    override suspend fun discard(prepared: PreparedImport) {
        discardGate?.await()
        discardFailure?.let { throw it }
        discarded += prepared
    }
}
