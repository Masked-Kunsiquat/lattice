package com.lattice.features.people.di

import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.features.people.CategoriesViewModel
import com.lattice.features.people.LabelsViewModel
import com.lattice.features.people.PeopleListViewModel
import com.lattice.features.people.PersonViewModel
import com.lattice.features.people.photo.PersonPhotoViewModel
import com.lattice.features.people.today.TodayViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val peopleModule = module {
    // The sort is remembered where the app binds AppearanceSettings (Android).
    viewModel { PeopleListViewModel(get(), get(), get(), get(), getOrNull<AppearanceSettings>()) }
    viewModelOf(::PersonViewModel)
    viewModelOf(::CategoriesViewModel)
    viewModelOf(::LabelsViewModel)
    viewModelOf(::TodayViewModel)
    viewModelOf(::PersonPhotoViewModel)
}
