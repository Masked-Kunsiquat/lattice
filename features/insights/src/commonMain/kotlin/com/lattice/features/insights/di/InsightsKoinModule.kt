package com.lattice.features.insights.di

import com.lattice.features.insights.InsightsViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** The Insights tab (#58). */
val insightsModule = module {
    viewModel { InsightsViewModel(get(), get(), get()) }
}
