package com.lattice.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** Queues and cancels the daily backup as unique periodic work. */
class BackupScheduler(context: Context) {
    private val context = context.applicationContext

    /** Queues the daily backup (every 24 h, battery not low). UPDATE keeps the existing schedule if nothing changed. */
    fun schedule() {
        val request = PeriodicWorkRequestBuilder<BackupWorker>(24, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Runs the worker once, now, beside the daily job: a periodic one cannot be forced early. */
    fun runOnceNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<BackupWorker>().build())
    }

    /** The same for the files Android carries ([PhoneBackupWorker]): they take as much room as the journal. */
    fun schedulePhoneBackup() {
        val request = PeriodicWorkRequestBuilder<PhoneBackupWorker>(24, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build())
            // Setting up encryption asks for the first ones itself ([runPhoneBackupNow]).
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PHONE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun runPhoneBackupNow() {
        WorkManager.getInstance(context)
            .enqueueUniqueWork(PHONE_NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<PhoneBackupWorker>().build())
    }

    fun cancelPhoneBackup() {
        WorkManager.getInstance(context).cancelUniqueWork(PHONE_WORK)
        WorkManager.getInstance(context).cancelUniqueWork(PHONE_NOW)
    }

    fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    companion object {
        const val WORK_NAME = "lattice-auto-backup"
        private const val NOW = "lattice-backup-now"
        private const val PHONE_WORK = "lattice-phone-backup"
        private const val PHONE_NOW = "lattice-phone-backup-now"
    }
}
