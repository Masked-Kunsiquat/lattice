package com.lattice.core.data.di

import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.backup.BackupRows
import com.lattice.core.data.daylio.DaylioImporter
import com.lattice.core.data.insights.InsightsRepository
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.NewNamesRepository
import com.lattice.core.data.repository.OldNamesRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.search.MeaningRepository
import com.lattice.core.data.search.SearchRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.SystemAppClock
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module
import shared.meaning.SharedTextModel

/**
 * Platform-neutral data-layer definitions. A platform module is loaded alongside it and binds
 * `LatticeDatabase`, `PhotoStore` and the `TextModelSource` (Android: `androidDataModule`).
 */
val commonDataModule = module {
    single<AppClock> { SystemAppClock }
    singleOf(::JournalRepository)
    singleOf(::PeopleRepository)
    single { OldNamesRepository(get(), get(), get(), get()) }
    single { NewNamesRepository(get(), get(), get(), get()) }
    singleOf(::PersonPhotoRepository)
    singleOf(::TrackerRepository)
    singleOf(::PersonMemoryRepository)
    singleOf(::RelationshipRepository)
    singleOf(::ReminderRepository)
    singleOf(::SearchRepository)
    single { SharedTextModel(get()) }
    single { MeaningRepository(get(), get(), get()) }
    singleOf(::InsightsRepository)
    singleOf(::BackupRepository) { bind<BackupRows>() }
    single { DaylioImporter(get(), get(), get(), get(), photosReady = getOrNull<DaylioPhotosReady>() ?: { true }) }
}

/** Platform answer to "can photos be stored now?" for the Daylio import (Android: recovery done, no pending swap). */
fun interface DaylioPhotosReady : suspend () -> Boolean
