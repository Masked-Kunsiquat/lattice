package com.lattice.features.insights.di

import com.lattice.features.insights.InsightsViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** The Insights tab (#58). */
val insightsModule = module {
    viewModelOf(::InsightsViewModel)
}
