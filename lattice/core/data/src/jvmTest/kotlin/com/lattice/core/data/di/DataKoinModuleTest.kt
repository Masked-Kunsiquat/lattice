package com.lattice.core.data.di

import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.backup.BackupRows
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.inMemoryTestDb
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.koin.test.verify.verify
import shared.meaning.TextModelSource

class DataKoinModuleTest {

    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun commonDataModuleVerifies() {
        // LatticeDatabase, PhotoStore and TextModelSource are bound per platform (androidDataModule on Android).
        commonDataModule.verify(extraTypes = listOf(LatticeDatabase::class, PhotoStore::class, TextModelSource::class))
    }

    @Test fun repositoriesResolveWithADatabase() {
        val db = inMemoryTestDb()
        val app = koinApplication {
            modules(
                commonDataModule,
                module {
                    single<LatticeDatabase> { db }
                    single<PhotoStore> { InMemoryPhotoStore() }
                },
            )
        }
        try {
            assertNotNull(app.koin.get<JournalRepository>())
            assertNotNull(app.koin.get<PeopleRepository>())
            assertNotNull(app.koin.get<TrackerRepository>())
            assertNotNull(app.koin.get<PersonPhotoRepository>())
            assertNotNull(app.koin.get<BackupRepository>())
            assertSame(app.koin.get<BackupRepository>(), app.koin.get<BackupRows>())
            assertNotNull(app.koin.get<PhotoStore>())
        } finally {
            app.close()
            db.close()
        }
    }
}
