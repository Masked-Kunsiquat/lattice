package com.lattice.features.journal.di

import com.lattice.features.journal.checkin.CheckInViewModel
import com.lattice.features.journal.entry.EntryEditorViewModel
import com.lattice.features.journal.entry.read.EntryViewModel
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.photos.PhotoViewerViewModel
import com.lattice.features.journal.search.MoreFiltersViewModel
import com.lattice.features.journal.search.SearchViewModel
import com.lattice.features.journal.timeline.TimelineViewModel
import org.koin.core.module.dsl.singleOf
import com.lattice.features.journal.timeline.composer.ComposerViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val journalModule = module {
    singleOf(::SaveMoments)
    viewModelOf(::CheckInViewModel)
    viewModelOf(::TimelineViewModel)
    viewModelOf(::ComposerViewModel)
    viewModelOf(::EntryEditorViewModel)
    viewModelOf(::EntryViewModel)
    viewModelOf(::PhotoViewerViewModel)
    viewModelOf(::SearchViewModel)
    viewModelOf(::MoreFiltersViewModel)
}
