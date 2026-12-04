package com.lattice.di

import com.lattice.core.data.di.dataModule
import com.lattice.core.ui.di.uiModule
import com.lattice.features.journal.di.journalModule
import com.lattice.features.people.di.peopleModule
import com.lattice.features.settings.di.settingsModule
import org.koin.dsl.module

/**
 * App-level definitions. The SAF launchers are not here: they belong to the activity (see
 * DocumentIo) and reach the UI through App's parameters.
 */
val appModule = module { }

val allModules = listOf(dataModule, uiModule, journalModule, peopleModule, settingsModule, appModule)
