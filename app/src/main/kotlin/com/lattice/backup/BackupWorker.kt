package com.lattice.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupTooLargeException
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.photos.PhotoMaintenance
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

private const val TAG = "BackupWorker"
private const val MAX_ATTEMPTS = 3

/**
 * The daily backup. Writes `lattice-backup-<yyyy-MM-dd>.zip` (dated by [AppClock.today]; the
 * export zip with its photos) into the chosen folder, replacing that day's file, then deletes all
 * but the newest 7 backups (`.json` files from older versions count with the `.zip` ones).
 *
 * - The file is written under `<name>.tmp` first and renamed when complete, so a failure never
 *   leaves half a backup under the real name. A provider that cannot rename gets the completed
 *   `.tmp` copied into the final name (the export runs once; the `.tmp` is removed only after the
 *   copy succeeded). `.tmp` files are ignored by retention.
 * - If the persisted permission is gone, or the folder is missing or refuses us (SecurityException,
 *   FileNotFoundException), the folder is cleared and the work cancelled; the result is still
 *   success so WorkManager does not retry. The Data screen then tells the user to choose again.
 * - Other failures (disk full, provider hiccup) retry a few times, then wait for the next day.
 * - While an import's photo swap is unresolved ([PhotoMaintenance.hasPendingSwap]) it writes
 *   nothing and retries (up to [MAX_ATTEMPTS] runs, like other errors). A backup too large to
 *   restore ([BackupTooLargeException]) fails the run. Neither records a success.
 * - [BackupFolderStore.recordSuccess] runs only after the write and retention succeeded, with how
 *   many photos the export had to leave out (shown on the Data screen).
 */
class BackupWorker(
    context: Context,
    params: WorkerParameters,
    private val store: BackupFolderStore,
    private val transfer: BackupTransfer,
    private val maintenance: PhotoMaintenance,
    private val clock: AppClock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // The folder was cleared while this run was queued: nothing to back up.
        val folder = store.folderUri.first()?.let(Uri::parse) ?: return Result.success()
        if (!store.hasPermission(folder)) return lost()
        return try {
            // A worker can start the process: let start-up recovery finish before reading photo files.
            maintenance.awaitReady()
            // An import's swap that recovery could not finish: the rows name photos that are not in
            // photos/ yet. Write nothing and record nothing; try again later.
            if (maintenance.hasPendingSwap()) {
                Log.w(TAG, "an import's photo swap is still pending; backup deferred (attempt ${runAttemptCount + 1})")
                // Same cap as other errors: then wait for the next day. Never a recorded success.
                return retryOrGiveUp()
            }
            val leftOut = withContext(Dispatchers.IO) {
                SafFolder(applicationContext.contentResolver, folder)
                    .writeBackup(backupFileName(clock.today())) { sink -> exportTo(sink) }
            }
            store.recordSuccess(clock.now(), leftOut)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            failed(e)
        } catch (e: FileNotFoundException) {
            failed(e)
        } catch (e: BackupTooLargeException) {
            // An import would refuse this backup; retrying cannot shrink it. Nothing is recorded.
            Log.w(TAG, "backup is too large to restore; not written")
            recordFailure()
            Result.failure()
        } catch (e: Exception) {
            Log.w(TAG, "backup failed (attempt ${runAttemptCount + 1})", e)
            retryOrGiveUp()
        }
    }

    /** Retries until [MAX_ATTEMPTS]; the last attempt records the failure (the Data screen shows it) and stops for today. */
    private suspend fun retryOrGiveUp(): Result {
        if (runAttemptCount + 1 < MAX_ATTEMPTS) return Result.retry()
        recordFailure()
        return Result.success()
    }

    /** Streams the export into [sink] and returns how many photos it left out. */
    private suspend fun exportTo(sink: BackupSink): Int =
        when (val result = transfer.export(sink)) {
            is DataResult.Success -> result.data.photosLeftOut
            is DataResult.Error -> throw result.throwable
            DataResult.Loading -> 0
        }

    /** A permission or missing-folder error: retried (default exponential backoff); lost only on the last attempt. */
    private suspend fun failed(e: Exception): Result {
        Log.w(TAG, "backup folder error (attempt ${runAttemptCount + 1})", e)
        return when (failureOutcome(permissionPresent = true, attempt = runAttemptCount, maxAttempts = MAX_ATTEMPTS)) {
            FailureOutcome.RETRY -> Result.retry()
            FailureOutcome.LOST -> lost()
        }
    }

    /**
     * Records that automatic backup gave up, for the Data screen. Best effort: a preferences write
     * that fails is logged, not thrown, so the run still ends as decided.
     */
    private suspend fun recordFailure() {
        try {
            store.recordFailure(clock.now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not record the failed backup", e)
        }
    }

    private suspend fun lost(): Result {
        Log.w(TAG, "backup folder is no longer usable; clearing it")
        store.markLost()
        recordFailure()
        return Result.success()
    }
}

/** A chosen folder (a tree URI) driven through [DocumentsContract], without the documentfile library. */
internal class SafFolder(private val resolver: ContentResolver, private val tree: Uri) {
    private class Child(val uri: Uri, val name: String)

    private val treeId = DocumentsContract.getTreeDocumentId(tree)
    private val parent = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)

    /**
     * Writes [finalName] (via a .tmp name) by running [export] against the file's stream, then
     * applies retention. Returns what [export] returned (the photos left out). A failure before the
     * file is in place throws; retention is best-effort and only logged, since the backup itself
     * succeeded. For a provider that cannot rename, the completed `.tmp` is copied into the final
     * file ([copyCompletedBackup]); [export] runs once.
     */
    suspend fun writeBackup(finalName: String, export: suspend (BackupSink) -> Int): Int {
        var leftOut = 0
        val tmpName = "$finalName.tmp"
        val existing = list() // the only listing of this run: retention reuses it
        // A leftover .tmp from an earlier failed run.
        existing.filter { it.name == tmpName }.forEach(::delete)

        // Not application/json: a provider may append an extension for a known type, which would
        // rename "x.json.tmp" to "x.json.tmp.json".
        val tmp = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", tmpName)
            ?: throw IOException("could not create the backup file")
        var tmpComplete = false
        try {
            leftOut = write(tmp, export)
            // Replace the same day's file: remove it only now that the new one is complete.
            existing.filter { it.name == finalName }.forEach(::delete)
            val renamed = try {
                DocumentsContract.renameDocument(resolver, tmp, finalName)
            } catch (e: UnsupportedOperationException) {
                null
            } catch (e: IllegalStateException) {
                null
            }
            if (renamed == null) {
                // The provider cannot rename: copy the completed .tmp into the final file (never a
                // second export: its left-out count and contents stay this run's). The .tmp is
                // deleted only after the copy succeeded.
                tmpComplete = true
                copyCompletedBackup(
                    openSource = { resolver.openInputStream(tmp) ?: throw IOException("the backup file could not be read") },
                    createTarget = {
                        DocumentsContract.createDocument(resolver, parent, "application/zip", finalName)
                            ?: throw IOException("could not create the backup file")
                    },
                    openTarget = ::openForWriting,
                    // A failed delete only leaves an old backup in the folder: the next run tries again.
                    deleteTarget = { deleteQuietly(resolver, it) },
                    deleteSource = { delete(tmp) },
                )
            }
        } catch (e: Exception) {
            // A completed .tmp the copy could not replace is kept: it may be the only full backup
            // (the next run deletes it before writing a new one).
            if (!tmpComplete) deleteQuietly(resolver, tmp)
            throw e
        }

        try {
            // `existing` never holds the new file's final name once replaced; protect it anyway
            // (a name list that includes it would otherwise let a skewed clock delete today's file).
            val names = existing.map { it.name }.filter { it != finalName } + finalName
            val doomed = filesToDelete(names, protect = finalName).toSet()
            existing.filter { it.name in doomed }.forEach(::delete)
        } catch (e: Exception) {
            Log.w(TAG, "retention failed; the backup was written", e)
        }
        return leftOut
    }

    private fun openForWriting(uri: Uri): OutputStream = try {
        resolver.openOutputStream(uri, "wt")
    } catch (e: IllegalArgumentException) {
        resolver.openOutputStream(uri, "w")
    } ?: throw IOException("the backup file could not be opened for writing")

    private suspend fun write(uri: Uri, export: suspend (BackupSink) -> Int): Int {
        val stream = openForWriting(uri)
        return stream.use { out ->
            val result = export(BackupSink { bytes, offset, length -> out.write(bytes, offset, length) })
            out.flush()
            result
        }
    }

    private fun delete(child: Child) = delete(child.uri)

    private fun delete(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (e: FileNotFoundException) {
            // Already gone.
        }
    }

    private fun list(): List<Child> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val cursor = try {
            resolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null,
            )
        } catch (e: IllegalArgumentException) {
            throw FileNotFoundException("the backup folder could not be listed: ${e.message}")
        } ?: throw FileNotFoundException("the backup folder could not be listed")
        return cursor.use {
            buildList {
                while (it.moveToNext()) {
                    add(Child(DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)), it.getString(1) ?: ""))
                }
            }
        }
    }
}

/**
 * Copies a completed backup ([openSource], the `.tmp`) into a new final file, for a provider that
 * cannot rename. A failed copy deletes the partial final file and keeps the source, which may be
 * the only complete backup; the source is deleted only after the copy succeeded.
 */
internal fun <T> copyCompletedBackup(
    openSource: () -> InputStream,
    createTarget: () -> T,
    openTarget: (T) -> OutputStream,
    deleteTarget: (T) -> Unit,
    deleteSource: () -> Unit,
) {
    openSource().use { input ->
        val target = createTarget()
        try {
            openTarget(target).use { out ->
                input.copyTo(out)
                out.flush()
            }
        } catch (e: Exception) {
            // Half a backup must never stay under the real name.
            deleteTarget(target)
            throw e
        }
    }
    deleteSource()
}

/** Deletes [uri], ignoring any failure but cancellation (the callers say why that is safe). */
private fun deleteQuietly(resolver: ContentResolver, uri: Uri) {
    try {
        DocumentsContract.deleteDocument(resolver, uri)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Ignored on purpose.
    }
}
