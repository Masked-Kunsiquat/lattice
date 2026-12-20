package com.lattice.features.settings.di

import com.lattice.features.settings.DataViewModel
import com.lattice.features.settings.licences.LicencesViewModel
import com.lattice.features.settings.NoPhotoRecoveryPending
import com.lattice.features.settings.PhotoRecoveryNotice
import com.lattice.features.settings.PhotoRecoveryStatus
import com.lattice.features.settings.TrackerBoardViewModel
import com.lattice.features.settings.RemindersViewModel
import com.lattice.features.settings.SuggestionsViewModel
import com.lattice.core.data.daylio.ZipWalker
import com.lattice.features.settings.daylio.DaylioImportViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val settingsModule = module {
    viewModelOf(::TrackerBoardViewModel)
    viewModelOf(::DataViewModel)
    viewModelOf(::SuggestionsViewModel)
    viewModelOf(::RemindersViewModel)
    // LicenceSource is bound on Android only; the licence pages are reachable only there.
    viewModelOf(::LicencesViewModel)
    // ZipWalker is bound on Android only; elsewhere the Daylio import is hidden.
    viewModel { DaylioImportViewModel(get(), get(), getOrNull<ZipWalker>()) }
    // One per process: the start-up "photos not restored yet" notice is shown once.
    // PhotoRecoveryStatus is bound by the Android app only: elsewhere nothing is pending, so App()
    // still starts.
    single { PhotoRecoveryNotice(getOrNull<PhotoRecoveryStatus>() ?: NoPhotoRecoveryPending) }
}
