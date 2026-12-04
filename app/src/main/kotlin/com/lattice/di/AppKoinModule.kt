package com.lattice.di

import com.lattice.core.data.di.dataModule
import com.lattice.core.ui.di.uiModule
import org.koin.dsl.module

/** App-level definitions (SAF launchers, the backup worker) arrive with the tasks that need them. */
val appModule = module { }

val allModules = listOf(dataModule, uiModule, appModule)
