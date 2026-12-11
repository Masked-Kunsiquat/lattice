package com.lattice.features.settings.di

import com.lattice.features.settings.DataViewModel
import com.lattice.features.settings.NoPhotoRecoveryPending
import com.lattice.features.settings.PhotoRecoveryNotice
import com.lattice.features.settings.PhotoRecoveryStatus
import com.lattice.features.settings.TrackerBoardViewModel
import com.lattice.features.settings.RemindersViewModel
import com.lattice.features.settings.SuggestionsViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val settingsModule = module {
    viewModelOf(::TrackerBoardViewModel)
    viewModelOf(::DataViewModel)
    viewModelOf(::SuggestionsViewModel)
    viewModelOf(::RemindersViewModel)
    // One per process: the start-up "photos not restored yet" notice is shown once.
    // PhotoRecoveryStatus is bound by the Android app only: elsewhere nothing is pending, so App()
    // still starts.
    single { PhotoRecoveryNotice(getOrNull<PhotoRecoveryStatus>() ?: NoPhotoRecoveryPending) }
}
