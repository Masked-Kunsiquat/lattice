package com.lattice.features.people.di

import com.lattice.features.people.CategoriesViewModel
import com.lattice.features.people.LabelsViewModel
import com.lattice.features.people.PeopleListViewModel
import com.lattice.features.people.PersonViewModel
import com.lattice.features.people.photo.PersonPhotoViewModel
import com.lattice.features.people.today.TodayViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val peopleModule = module {
    viewModelOf(::PeopleListViewModel)
    viewModelOf(::PersonViewModel)
    viewModelOf(::CategoriesViewModel)
    viewModelOf(::LabelsViewModel)
    viewModelOf(::TodayViewModel)
    viewModelOf(::PersonPhotoViewModel)
}
