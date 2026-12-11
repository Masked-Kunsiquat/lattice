package com.lattice.features.settings.di

import com.lattice.features.settings.DataViewModel
import com.lattice.features.settings.PhotoRecoveryNotice
import com.lattice.features.settings.TrackerBoardViewModel
import com.lattice.features.settings.RemindersViewModel
import com.lattice.features.settings.SuggestionsViewModel
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val settingsModule = module {
    viewModelOf(::TrackerBoardViewModel)
    viewModelOf(::DataViewModel)
    viewModelOf(::SuggestionsViewModel)
    viewModelOf(::RemindersViewModel)
    // One per process: the start-up "photos not restored yet" notice is shown once.
    singleOf(::PhotoRecoveryNotice)
}
