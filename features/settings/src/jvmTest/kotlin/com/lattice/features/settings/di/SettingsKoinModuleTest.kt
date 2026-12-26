package com.lattice.features.settings.di

import com.lattice.core.ai.NanoInitializer
import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.core.data.time.AppClock
import com.lattice.features.settings.AutoBackupSettings
import com.lattice.features.settings.PhotoRecoveryNotice
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.dsl.koinApplication
import org.koin.test.verify.verify

class SettingsKoinModuleTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun settingsModuleVerifies() {
        settingsModule.verify(
            extraTypes = listOf(
                TrackerRepository::class,
                BackupRepository::class,
                BackupTransfer::class,
                com.lattice.core.data.backup.BackupEncryption::class,
                com.lattice.core.ui.photos.PhotoMemory::class,
                com.lattice.features.settings.encryption.EncryptionPurpose::class,
                JournalRepository::class,
                com.lattice.core.data.repository.PersonPhotoRepository::class,
                AppClock::class,
                AutoBackupSettings::class,
                com.lattice.features.settings.PhotoRecoveryStatus::class,
                ReminderSettings::class,
                SuggestionSettings::class,
                com.lattice.core.data.settings.AppearanceSettings::class,
                NanoInitializer::class,
                com.lattice.core.data.daylio.DaylioImporter::class,
                com.lattice.core.data.daylio.ZipWalker::class,
                com.lattice.features.settings.licenses.LicenseSource::class,
                com.lattice.features.settings.AppInfo::class,
                com.lattice.core.data.repository.RelationshipRepository::class,
                com.lattice.core.data.repository.PersonMemoryRepository::class,
            ),
        )
    }

    /** A host without the Android binding (another platform, a Compose test of App()) still gets the notice. */
    @Test fun theRecoveryNoticeResolvesWithoutAStatusBinding() {
        val app = koinApplication { modules(settingsModule) }
        try {
            val notice = app.koin.get<PhotoRecoveryNotice>()
            runBlocking { notice.check() }
            assertFalse(notice.visible.value)
        } finally {
            app.close()
        }
    }
}
