package com.lattice.features.journal.di

import com.lattice.features.journal.entry.read.EntryViewModel
import com.lattice.features.journal.form.EntryFormViewModel
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.photos.PhotoViewerViewModel
import com.lattice.features.journal.search.MoreFiltersViewModel
import com.lattice.features.journal.search.SearchViewModel
import com.lattice.features.journal.timeline.TimelineViewModel
import com.lattice.features.journal.timeline.composer.ComposerViewModel
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val journalModule = module {
    singleOf(::SaveMoments)
    viewModelOf(::EntryFormViewModel)
    viewModelOf(::TimelineViewModel)
    viewModelOf(::ComposerViewModel)
    viewModelOf(::EntryViewModel)
    viewModelOf(::PhotoViewerViewModel)
    viewModelOf(::SearchViewModel)
    viewModelOf(::MoreFiltersViewModel)
}
