package com.lattice.features.people.di

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.insights.InsightsRepository
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.core.data.time.AppClock
import kotlin.test.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

class PeopleKoinModuleTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun peopleModuleVerifies() {
        peopleModule.verify(
            extraTypes = listOf(
                PeopleRepository::class, JournalRepository::class,
                PersonMemoryRepository::class,
                PersonPhotoRepository::class,
                RelationshipRepository::class,
                ReminderRepository::class,
                InsightsRepository::class,
                AppClock::class,
                AppearanceSettings::class,
                SavedStateHandle::class,
            ),
        )
    }
}
