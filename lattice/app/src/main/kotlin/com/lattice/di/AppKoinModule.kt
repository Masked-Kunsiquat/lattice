package com.lattice.di

import com.lattice.BuildConfig
import com.lattice.ai.MlKitDetailSuggester
import com.lattice.ai.MlKitHeadingChooser
import com.lattice.ai.NanoModel
import com.lattice.appearance.AppearanceStore
import com.lattice.backup.AndroidPhoneBackup
import com.lattice.backup.BackupFolderStore
import com.lattice.backup.BackupScheduler
import com.lattice.backup.BackupSharing
import com.lattice.backup.BackupWorker
import com.lattice.backup.PhoneBackupWorker
import com.lattice.core.ai.DetailSuggester
import com.lattice.core.ai.SentenceDetailSuggester
import com.lattice.core.data.di.dataModule
import com.lattice.core.data.photos.PhotoMaintenance
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.core.data.settings.OldNamesSettings
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.ui.di.uiModule
import com.lattice.core.ui.photos.PickedPhotoInbox
import com.lattice.data.DocumentCallbacks
import com.lattice.data.RawLicenseSource
import com.lattice.features.insights.di.insightsModule
import com.lattice.features.journal.di.journalModule
import com.lattice.features.people.di.peopleModule
import com.lattice.features.settings.AppInfo
import com.lattice.features.settings.AutoBackupSettings
import com.lattice.features.settings.PhoneBackup
import com.lattice.features.settings.PhotoRecoveryStatus
import com.lattice.features.settings.di.settingsModule
import com.lattice.features.settings.licenses.LicenseSource
import com.lattice.meaning.MeaningReading
import com.lattice.meaning.MeaningWorker
import com.lattice.names.OldNamesStore
import com.lattice.reminders.CheckInReminderWorker
import com.lattice.reminders.DigestWorker
import com.lattice.reminders.ReminderScheduler
import com.lattice.reminders.ReminderStore
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.withOptions
import org.koin.dsl.module
import shared.nano.NanoInitializer
import shared.nano.mlkit.MlKitNanoInitializer

/**
 * App-level definitions. The SAF launchers and the notification permission launcher are not here:
 * they belong to the activity (see DocumentIo, AndroidNotificationAccess) and reach the UI through
 * App's parameters.
 */
val appModule = module {
    singleOf(::BackupScheduler)
    single { BackupFolderStore(androidContext(), get<BackupScheduler>(), get<AppClock>()) } withOptions { bind<AutoBackupSettings>() }
    workerOf(::BackupWorker)
    single { AndroidPhoneBackup(androidContext(), get(), get(), get(), get()) } withOptions { bind<PhoneBackup>() }
    workerOf(::PhoneBackupWorker)
    single { BackupSharing(androidContext(), get<AppClock>()) }
    // The Data screen's "photos are still being restored" note: asked after start-up recovery ran.
    single<PhotoRecoveryStatus> {
        val maintenance = get<PhotoMaintenance>()
        PhotoRecoveryStatus {
            maintenance.awaitReady()
            maintenance.hasPendingSwap()
        }
    }
    // The scheduler is injected lazily: it needs the store, and the store's setters reschedule.
    single { ReminderStore(androidContext(), inject<ReminderScheduler>()) } withOptions {
        bind<ReminderSettings>()
        bind<SuggestionSettings>()
    }
    // How the app looks (mood faces), read before the first draw: its own DataStore.
    single { AppearanceStore(androidContext()) } withOptions { bind<AppearanceSettings>() }
    single { OldNamesStore(androidContext()) } withOptions { bind<OldNamesSettings>() }
    singleOf(::MeaningReading)
    workerOf(::MeaningWorker)
    singleOf(::ReminderScheduler)
    workerOf(::DigestWorker)
    workerOf(::CheckInReminderWorker)
    // Photos picked while the activity was being recreated wait here for the screen (one per process).
    single { PickedPhotoInbox() }
    // Process-wide, like the photo inbox: a SAF result that reaches a recreated activity still finds its callback.
    single { DocumentCallbacks() }
    // The open-source licenses page (#134) reads the list the build generated.
    single<LicenseSource> { RawLicenseSource(androidContext()) }
    // The Settings home's footer (#168) shows the package's version.
    single<AppInfo> {
        object : AppInfo {
            override val versionName: String = BuildConfig.VERSION_NAME
        }
    }
    // Gemini Nano via ML Kit (AICore). The client is created on first use, not here.
    single<NanoInitializer> { MlKitNanoInitializer { NanoModel.client } }
    single<DetailSuggester> { SentenceDetailSuggester(MlKitHeadingChooser(), fallback = MlKitDetailSuggester()) }
}

val allModules = listOf(dataModule, uiModule, journalModule, peopleModule, insightsModule, settingsModule, appModule)
