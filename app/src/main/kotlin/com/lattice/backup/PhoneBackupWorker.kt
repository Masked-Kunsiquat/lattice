package com.lattice.backup

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lattice.core.data.backup.BackupTooLargeException
import com.lattice.core.data.backup.EncryptionUnreadableException
import kotlinx.coroutines.CancellationException

private const val TAG = "PhoneBackupWorker"
private const val MAX_ATTEMPTS = 3

/**
 * Once a day while backups are encrypted: new files for Android to carry ([AndroidPhoneBackup.make]). It
 * needs no backup folder, and is no part of [BackupWorker]: one failing must not stop the other.
 */
class PhoneBackupWorker(
    context: Context,
    params: WorkerParameters,
    private val phoneBackup: AndroidPhoneBackup,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        phoneBackup.make()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: EncryptionUnreadableException) {
        Result.success() // the backup page says so; a retry can't help
    } catch (e: BackupTooLargeException) {
        Log.w(TAG, "too large to restore; not written")
        Result.success()
    } catch (e: Exception) {
        Log.w(TAG, "failed (attempt ${runAttemptCount + 1})", e)
        // The page shows the day of the last one that worked.
        if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.success()
    }
}
