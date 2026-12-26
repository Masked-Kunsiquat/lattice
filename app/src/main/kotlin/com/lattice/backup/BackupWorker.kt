package com.lattice.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lattice.core.data.backup.BackupEncryption
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupTooLargeException
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.EncryptionUnreadableException
import com.lattice.core.data.photos.PhotoMaintenance
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import com.lattice.data.openForWriting
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "BackupWorker"
private const val MAX_ATTEMPTS = 3

/**
 * The daily backup. Writes `lattice-backup-<yyyy-MM-dd>.zip`, or `…-encrypted.zip` when backups are
 * encrypted (dated by [AppClock.today]; the export zip with its photos) into the chosen folder, replacing that day's file, then deletes all
 * but the newest 7 backups (`.json` files from older versions count with the `.zip` ones).
 *
 * - The file is written under `<name>.tmp` first and renamed when complete, so a failure never
 *   leaves half a backup under the real name. A provider that cannot rename gets the completed
 *   `.tmp` copied into the final name (the export runs once). A finished `.tmp` that could not be
 *   put in place is kept until a later backup is ([BackupFolder.writeBackup]).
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
    private val encryption: BackupEncryption,
    private val clock: AppClock,
) : CoroutineWorker(context, params) {

    // The daily run and one asked for now may meet: each would delete the other's half-written file.
    override suspend fun doWork(): Result = oneAtATime.withLock { backUp() }

    private suspend fun backUp(): Result {
        // The folder was cleared while this run was queued: nothing to back up.
        val folder = store.folderUri.first()?.let(Uri::parse) ?: return Result.success()
        if (!hasPermission(folder)) return lost(folder)
        return try {
            // A worker can start the process: let start-up recovery finish before reading photo files.
            maintenance.awaitReady()
            // An import's swap that recovery could not finish: the rows name photos that are not in
            // photos/ yet. Write nothing and record nothing; try again later.
            if (maintenance.hasPendingSwap()) {
                Log.w(TAG, "an import's photo swap is still pending; backup deferred (attempt ${runAttemptCount + 1})")
                // Same cap as other errors: then wait for the next day. Never a recorded success.
                return retryOrGiveUp(folder)
            }
            val encrypted = encryption.state.first().encrypts()
            val leftOut = withContext(Dispatchers.IO) {
                SafFolder(applicationContext.contentResolver, folder)
                    .writeBackup(backupFileName(clock.today(), encrypted), store.finishedTmp(), store::recordFinishedTmp) {
                        transfer.exportAs(encrypted, sink = it)
                    }
            }
            store.recordSuccess(folder.toString(), clock.now(), leftOut, encrypted)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            failed(folder, e)
        } catch (e: FileNotFoundException) {
            failed(folder, e)
        } catch (e: EncryptionUnreadableException) {
            // Never a readable backup instead. It stays so until it is set up again: no use in a retry.
            Log.w(TAG, "backups should be encrypted and can't be; not written")
            recordFailure(folder)
            Result.success()
        } catch (e: BackupTooLargeException) {
            // An import would refuse this backup; retrying cannot shrink it. Nothing is recorded.
            Log.w(TAG, "backup is too large to restore; not written")
            recordFailure(folder)
            Result.failure()
        } catch (e: Exception) {
            Log.w(TAG, "backup failed (attempt ${runAttemptCount + 1})", e)
            retryOrGiveUp(folder)
        }
    }

    /** Retries until [MAX_ATTEMPTS]; the last attempt records the failure (the Data screen shows it) and stops for today. */
    private suspend fun retryOrGiveUp(folder: Uri): Result {
        if (runAttemptCount + 1 < MAX_ATTEMPTS) return Result.retry()
        recordFailure(folder)
        return Result.success()
    }

    /** A permission or missing-folder error: retried (default exponential backoff); lost only on the last attempt. */
    private suspend fun failed(folder: Uri, e: Exception): Result {
        Log.w(TAG, "backup folder error (attempt ${runAttemptCount + 1})", e)
        return when (failureOutcome(permissionPresent = true, attempt = runAttemptCount, maxAttempts = MAX_ATTEMPTS)) {
            FailureOutcome.RETRY -> Result.retry()
            FailureOutcome.LOST -> lost(folder)
        }
    }

    /**
     * Records that automatic backup gave up, for the Data screen. Best effort: a preferences write
     * that fails is logged, not thrown, so the run still ends as decided.
     */
    private suspend fun recordFailure(folder: Uri) {
        try {
            store.recordFailure(folder.toString(), clock.now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not record the failed backup", e)
        }
    }

    private suspend fun lost(folder: Uri): Result {
        Log.w(TAG, "backup folder is no longer usable; clearing it")
        store.markLost(folder.toString())
        return Result.success()
    }

    /** True while the persisted write permission for [folder] is still held. */
    private fun hasPermission(folder: Uri): Boolean =
        applicationContext.contentResolver.persistedUriPermissions.any { it.uri == folder && it.isWritePermission }
}

/** A chosen folder (a tree URI) driven through [DocumentsContract], without the documentfile library. */
internal class SafFolder(private val resolver: ContentResolver, private val tree: Uri) : BackupFolder<Uri> {
    private val treeId = DocumentsContract.getTreeDocumentId(tree)
    private val parent = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)

    override fun create(name: String, mime: String): Uri =
        DocumentsContract.createDocument(resolver, parent, mime, name) ?: throw IOException("could not create the backup file")

    override fun read(file: Uri): InputStream =
        resolver.openInputStream(file) ?: throw IOException("the backup file could not be read")

    override fun write(file: Uri): OutputStream = resolver.openForWriting(file)

    override fun rename(file: Uri, name: String): Boolean = DocumentsContract.renameDocument(resolver, file, name) != null

    override fun delete(file: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, file)
        } catch (e: FileNotFoundException) {
            // Already gone.
        }
    }

    override fun list(): List<BackupFolder.Item<Uri>> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val cursor = try {
            resolver.query(
                children,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null,
                null,
                null,
            )
        } catch (e: IllegalArgumentException) {
            throw FileNotFoundException("the backup folder could not be listed: ${e.message}")
        } ?: throw FileNotFoundException("the backup folder could not be listed")
        return cursor.use {
            buildList {
                while (it.moveToNext()) {
                    // A folder is never a backup, whatever its name: deleting one takes all that is in it.
                    if (it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    add(BackupFolder.Item(DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)), it.getString(1) ?: ""))
                }
            }
        }
    }
}

/** Whether a backup made now is encrypted. Throws when it should be and can't: never a readable one instead. */
internal fun EncryptionState.encrypts(): Boolean = when (this) {
    EncryptionState.Off -> false
    is EncryptionState.On -> true
    EncryptionState.Unreadable -> throw EncryptionUnreadableException()
}

/**
 * Streams the export into [sink] and returns how many photos it left out. Throws if it did not come
 * out as the file's name says ([encrypted]): the setting changed meanwhile, and the next try sees it.
 */
internal suspend fun BackupTransfer.exportAs(encrypted: Boolean, photos: Boolean = true, sink: BackupSink): Int =
    when (val result = export(photos = photos, sink = sink)) {
        is DataResult.Success -> {
            check(result.data.encrypted == encrypted) { "The encryption setting changed during the backup" }
            result.data.photosLeftOut
        }

        is DataResult.Error -> throw result.throwable

        DataResult.Loading -> error("An export never ends as Loading")
    }
