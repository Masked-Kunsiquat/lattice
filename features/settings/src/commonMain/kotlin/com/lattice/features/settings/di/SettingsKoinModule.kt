package com.lattice.features.settings.di

import com.lattice.features.settings.DataViewModel
import com.lattice.features.settings.TrackerBoardViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val settingsModule = module {
    viewModelOf(::TrackerBoardViewModel)
    viewModelOf(::DataViewModel)
}
