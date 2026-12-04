package com.lattice.features.journal.di

import com.lattice.features.journal.checkin.CheckInViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val journalModule = module {
    viewModelOf(::CheckInViewModel)
}
