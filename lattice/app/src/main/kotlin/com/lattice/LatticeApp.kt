package com.lattice

import android.app.Application
import android.util.Log
import androidx.work.ExistingWorkPolicy
import com.lattice.backup.AndroidPhoneBackup
import com.lattice.backup.BackupFolderStore
import com.lattice.backup.BackupScheduler
import com.lattice.backup.BackupSharing
import com.lattice.core.data.photos.PhotoMaintenance
import com.lattice.debug.debugModules
import com.lattice.di.allModules
import com.lattice.meaning.MeaningReading
import com.lattice.reminders.ReminderNotifications
import com.lattice.reminders.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

/**
 * The Application class. Starts Koin with [allModules]. `workManagerFactory()` registers Koin's
 * worker factory with WorkManager, so the default WorkManager initializer is removed in the manifest.
 */
class LatticeApp : Application() {
    private val folderStore: BackupFolderStore by inject()
    private val scheduler: BackupScheduler by inject()
    private val reminderScheduler: ReminderScheduler by inject()

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@LatticeApp)
            workManagerFactory()
            modules(allModules + debugModules)
        }
        ReminderNotifications.ensureChannels(this)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        // If a backup folder is set, make sure the daily job is queued (a no-op when it already is).
        // An unreadable settings file must not kill the process: it would do so at every start.
        scope.launch {
            try {
                if (folderStore.folderUri.first() != null) scheduler.schedule()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("LatticeApp", "backup schedule failed", e)
            }
        }
        // A shared backup stays a day for the app it was sent to; it takes as much room as the journal.
        scope.launch {
            try {
                get<BackupSharing>().sweep()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("LatticeApp", "shared backup sweep failed: ${e::class.java.simpleName}")
            }
        }
        // What Android carries to a new phone or the cloud: made daily, and only while backups are encrypted.
        scope.launch {
            try {
                get<AndroidPhoneBackup>().follow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("LatticeApp", "phone backup schedule failed", e)
            }
        }
        // Finish or undo an interrupted import, then sweep photo files no row names. Imports wait
        // for this (PhotoMaintenance.awaitReady); a failure is logged inside and releases them.
        // The lookup is resolved here, inside the guard, and the database opens inside run(): a lost
        // database key must reach MainActivity's recovery screen, not kill the process.
        scope.launch {
            try {
                get<PhotoMaintenance>().run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w("LatticeApp", "photo maintenance failed: ${e::class.java.simpleName}")
            }
        }
        // Entries become findable by meaning in the background. Like above, the database opens inside the guard.
        scope.launch {
            try {
                get<PhotoMaintenance>().awaitReady()
                get<MeaningReading>().follow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w("LatticeApp", "reading meanings failed: ${e::class.java.simpleName}")
            }
        }
        // Make sure each enabled reminder is queued. KEEP: this process may have started just to
        // run a reminder worker, and REPLACE would cancel it. Changes reschedule on their own.
        scope.launch {
            try {
                reminderScheduler.reschedule(ExistingWorkPolicy.KEEP)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("LatticeApp", "reminder schedule failed", e)
            }
        }
    }
}
