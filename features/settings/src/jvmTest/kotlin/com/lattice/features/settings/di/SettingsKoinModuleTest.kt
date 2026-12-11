package com.lattice.features.settings.di

import com.lattice.core.ai.NanoInitializer
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.time.AppClock
import com.lattice.features.settings.AutoBackupSettings
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify
import kotlin.test.Test

class SettingsKoinModuleTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test fun settingsModuleVerifies() {
        settingsModule.verify(extraTypes = listOf(TrackerRepository::class, BackupRepository::class, BackupTransfer::class, JournalRepository::class, AppClock::class, AutoBackupSettings::class, com.lattice.features.settings.PhotoRecoveryStatus::class, ReminderSettings::class, SuggestionSettings::class, NanoInitializer::class))
    }
}
