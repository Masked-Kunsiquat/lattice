package com.lattice.core.data.di

import org.koin.dsl.module

/** Android-only data-layer definitions (the encrypted database lands here). */
val androidDataModule = module { }

/**
 * The Android data layer: [commonDataModule] plus [androidDataModule].
 *
 * Declared after [androidDataModule]: top-level vals in one file initialize in order.
 */
val dataModule = module {
    includes(commonDataModule, androidDataModule)
}
