package com.lattice.features.insights.di

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.insights.InsightsRepository
import com.lattice.core.data.time.AppClock
import kotlin.test.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

class InsightsKoinModuleTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun insightsModuleVerifies() {
        insightsModule.verify(extraTypes = listOf(InsightsRepository::class, AppClock::class, SavedStateHandle::class))
    }
}
