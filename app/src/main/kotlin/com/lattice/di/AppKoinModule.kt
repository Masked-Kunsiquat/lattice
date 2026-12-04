package com.lattice.di

import com.lattice.core.data.di.dataModule
import com.lattice.core.ui.di.uiModule
import com.lattice.features.journal.di.journalModule
import com.lattice.features.people.di.peopleModule
import com.lattice.features.settings.di.settingsModule
import com.lattice.backup.BackupFolderStore
import com.lattice.backup.BackupScheduler
import com.lattice.backup.BackupWorker
import com.lattice.features.settings.AutoBackupSettings
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.bind
import org.koin.dsl.module

/**
 * App-level definitions. The SAF launchers are not here: they belong to the activity (see
 * DocumentIo) and reach the UI through App's parameters.
 */
val appModule = module {
    singleOf(::BackupScheduler)
    singleOf(::BackupFolderStore) { bind<AutoBackupSettings>() }
    workerOf(::BackupWorker)
}

val allModules = listOf(dataModule, uiModule, journalModule, peopleModule, settingsModule, appModule)
