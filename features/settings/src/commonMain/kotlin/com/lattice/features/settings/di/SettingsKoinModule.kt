package com.lattice.features.settings.di

import com.lattice.core.data.daylio.ZipWalker
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.features.settings.AppInfo
import com.lattice.features.settings.AutoBackupSettings
import com.lattice.features.settings.AutoBackupViewModel
import com.lattice.features.settings.DataViewModel
import com.lattice.features.settings.NoPhotoRecoveryPending
import com.lattice.features.settings.PhoneBackup
import com.lattice.features.settings.PhotoRecoveryNotice
import com.lattice.features.settings.PhotoRecoveryStatus
import com.lattice.features.settings.RemindersViewModel
import com.lattice.features.settings.SuggestionsViewModel
import com.lattice.features.settings.TrackerBoardViewModel
import com.lattice.features.settings.daylio.DaylioImportViewModel
import com.lattice.features.settings.encryption.EncryptionPurpose
import com.lattice.features.settings.encryption.EncryptionViewModel
import com.lattice.features.settings.faces.MoodFacesViewModel
import com.lattice.features.settings.home.SettingsHomeViewModel
import com.lattice.features.settings.licences.LicencesViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val settingsModule = module {
    viewModelOf(::TrackerBoardViewModel)
    // PhoneBackup is bound on Android only.
    viewModel { DataViewModel(get(), get(), get(), get(), get(), get(), get(), getOrNull<PhoneBackup>()) }
    viewModelOf(::AutoBackupViewModel)
    viewModel { (purpose: EncryptionPurpose) -> EncryptionViewModel(purpose, get(), get(), getOrNull<PhoneBackup>(), get()) }
    viewModelOf(::SuggestionsViewModel)
    viewModelOf(::RemindersViewModel)
    // AppearanceSettings is bound by the Android app; the page is reachable only where it is.
    viewModelOf(::MoodFacesViewModel)
    // AutoBackupSettings and AppInfo are bound on Android only; elsewhere those rows keep their
    // static subtitle and the footer has no version line.
    viewModel {
        SettingsHomeViewModel(get(), get(), get(), get(), get(), getOrNull<AutoBackupSettings>(), getOrNull<AppInfo>(), getOrNull<AppearanceSettings>(), get())
    }
    // LicenceSource is bound on Android only; the licence pages are reachable only there.
    viewModelOf(::LicencesViewModel)
    // ZipWalker is bound on Android only; elsewhere the Daylio import is hidden.
    viewModel { DaylioImportViewModel(get(), get(), getOrNull<ZipWalker>()) }
    // One per process: the start-up "photos not restored yet" notice is shown once.
    // PhotoRecoveryStatus is bound by the Android app only: elsewhere nothing is pending, so App()
    // still starts.
    single { PhotoRecoveryNotice(getOrNull<PhotoRecoveryStatus>() ?: NoPhotoRecoveryPending) }
}
