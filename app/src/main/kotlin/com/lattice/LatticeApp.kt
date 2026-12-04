package com.lattice

import android.app.Application
import com.lattice.backup.BackupFolderStore
import com.lattice.backup.BackupScheduler
import com.lattice.di.allModules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@LatticeApp)
            workManagerFactory()
            modules(allModules)
        }
        // If a backup folder is set, make sure the daily job is queued (a no-op when it already is).
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            if (folderStore.folderUri.first() != null) scheduler.schedule()
        }
    }
}
