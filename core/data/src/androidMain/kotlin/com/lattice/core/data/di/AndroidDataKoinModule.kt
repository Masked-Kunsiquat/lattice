package com.lattice.core.data.di

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.getDatabase
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Android-only data-layer definitions: the SQLCipher-encrypted database and its DAOs. */
val androidDataModule = module {
    single<LatticeDatabase> { LatticeDatabase.getDatabase(androidContext()) }
    single { get<LatticeDatabase>().journalDao() }
    single { get<LatticeDatabase>().peopleDao() }
    single { get<LatticeDatabase>().trackerDao() }
}

/**
 * The Android data layer: [commonDataModule] plus [androidDataModule].
 *
 * Declared after [androidDataModule]: top-level vals in one file initialize in order.
 */
val dataModule = module {
    includes(commonDataModule, androidDataModule)
}
