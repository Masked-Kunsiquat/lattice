package com.lattice.features.settings.di

import com.lattice.features.settings.DataViewModel
import com.lattice.features.settings.TrackerBoardViewModel
import com.lattice.features.settings.NotificationAccess
import com.lattice.features.settings.RemindersViewModel
import com.lattice.features.settings.SuggestionsViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val settingsModule = module {
    viewModelOf(::TrackerBoardViewModel)
    viewModelOf(::DataViewModel)
    viewModelOf(::SuggestionsViewModel)
    // The NotificationAccess is passed by the screen (parametersOf): it is a platform object.
    viewModel { params -> RemindersViewModel(get(), get(), params.get<NotificationAccess>()) }
}
