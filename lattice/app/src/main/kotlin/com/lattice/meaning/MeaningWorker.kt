package com.lattice.meaning

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lattice.core.data.search.MeaningRepository
import kotlinx.coroutines.CancellationException
import shared.base.result.getOrThrow

private const val TAG = "MeaningWorker"
private const val MAX_ATTEMPTS = 3

/** Reads the entries that aren't ready for search by meaning. Stopped (after ten minutes, by Android), it goes on where it was. */
class MeaningWorker(
    context: Context,
    params: WorkerParameters,
    private val meanings: MeaningRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        meanings.readNew().getOrThrow()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        // Throwable: a phone that can't load the model's library throws an Error. Only the kind: it may carry an entry's text.
        Log.w(TAG, "failed (attempt ${runAttemptCount + 1}): ${e::class.java.simpleName}")
        // The next start of the app tries again; search by words works meanwhile.
        if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
    }
}
