package com.lattice.core.data.photos

import android.util.Log
import com.lattice.core.data.backup.BackupRows
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Start-up photo maintenance, once per process: [PhotoSwap.recover] (finish or undo an import
 * that was interrupted), and only then [PhotoFiles.sweep] against the rows' file names. An import
 * must not stage or commit before this has finished, so it calls [awaitReady] first.
 *
 * A failure (the database cannot be opened, a folder cannot be moved) is passed to [onFailure]
 * and releases [awaitReady] all the same; the sweep is skipped, since it must never run against
 * an unresolved swap. Nothing here logs a file name; the default [onFailure] logs the exception
 * type only.
 */
class PhotoMaintenance(
    private val swap: PhotoSwap,
    private val files: PhotoFiles,
    private val rows: BackupRows,
    private val onFailure: (Throwable) -> Unit = { Log.w(TAG, "photo maintenance failed: ${it::class.java.simpleName}") },
) {
    private val lock = Mutex()
    private val ready = CompletableDeferred<Unit>()

    /** Recovers, then sweeps. Later calls return at once. */
    suspend fun run() {
        lock.withLock {
            if (ready.isCompleted) return
            try {
                withContext(Dispatchers.IO) {
                    swap.recover()
                    files.sweep(rows.photoFileNames())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onFailure(e)
            }
            ready.complete(Unit)
        }
    }

    /** Suspends until [run] has finished, whether it succeeded or failed. */
    suspend fun awaitReady() {
        ready.await()
    }

    private companion object {
        const val TAG = "PhotoMaintenance"
    }
}
