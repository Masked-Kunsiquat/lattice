package com.lattice.core.data.di

import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.SystemAppClock
import org.koin.dsl.module

/** Platform-neutral data-layer definitions. A platform module is loaded alongside it. */
val commonDataModule = module {
    single<AppClock> { SystemAppClock }
}
