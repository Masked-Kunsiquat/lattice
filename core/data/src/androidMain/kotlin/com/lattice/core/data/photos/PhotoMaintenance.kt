package com.lattice.core.data.photos

import android.util.Log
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
 * [photoFileNames] is a lazy lookup: constructing this class opens nothing, so a database whose
 * key is lost fails inside [run], not while the object is being built.
 *
 * A failure (the database cannot be opened, a folder cannot be moved) is passed to [onFailure]
 * and releases [awaitReady] all the same; the sweep is skipped, since it must never run against
 * an unresolved swap. Nothing here logs a file name; the default [onFailure] logs the exception
 * type only.
 *
 * A cancelled [run] (the process scope going away) also releases [awaitReady], on purpose: callers
 * must never hang on it. It is not retried in this process, and that is safe: an unresolved swap
 * still shows as [hasPendingSwap], which every caller checks itself (a commit refuses, an export
 * finishes the swap first or fails, adding a photo refuses), and the sweep just waits for the next
 * start.
 */
class PhotoMaintenance(
    private val swap: PhotoSwap,
    private val files: PhotoFiles,
    private val photoFileNames: suspend () -> Set<String>,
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
                    files.sweep(photoFileNames())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onFailure(e)
            } finally {
                // Success, failure or cancellation: never leave an import waiting forever (see the class doc).
                ready.complete(Unit)
            }
        }
    }

    /** Suspends until [run] has finished, whether it succeeded or failed. */
    suspend fun awaitReady() {
        ready.await()
    }

    /**
     * True while an import's swap is unresolved ([PhotoSwap.hasPendingSwap]): recovery failed or an
     * import is committing. Adding a photo is refused then, and a daily backup tries again later.
     */
    fun hasPendingSwap(): Boolean = swap.hasPendingSwap()

    private companion object {
        const val TAG = "PhotoMaintenance"
    }
}
