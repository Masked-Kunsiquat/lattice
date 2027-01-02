package com.lattice.features.journal.di

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.ai.DetailSuggester
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.search.MeaningRepository
import com.lattice.core.data.search.SearchRepository
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.core.data.time.AppClock
import com.lattice.features.journal.form.FormStart
import kotlin.test.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify
import shared.nano.NanoInitializer

class JournalKoinModuleTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun journalModuleVerifies() {
        journalModule.verify(
            extraTypes = listOf(
                JournalRepository::class,
                PeopleRepository::class,
                PersonMemoryRepository::class,
                TrackerRepository::class,
                AppClock::class,
                DetailSuggester::class,
                SuggestionSettings::class,
                ReminderSettings::class,
                NanoInitializer::class,
                SavedStateHandle::class,
                PhotoStore::class,
                SearchRepository::class,
                MeaningRepository::class,
                // Handed over by the screen, not by Koin.
                FormStart::class,
            ),
        )
    }
}
