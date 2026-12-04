package com.lattice.features.journal.di

import com.lattice.features.journal.checkin.CheckInViewModel
import com.lattice.features.journal.entry.EntryEditorViewModel
import com.lattice.features.journal.timeline.TimelineViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val journalModule = module {
    viewModelOf(::CheckInViewModel)
    viewModelOf(::TimelineViewModel)
    viewModelOf(::EntryEditorViewModel)
}
