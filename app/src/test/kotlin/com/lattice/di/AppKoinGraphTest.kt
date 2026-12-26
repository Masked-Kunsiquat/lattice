package com.lattice.di

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.work.WorkerParameters
import com.lattice.core.data.backup.BackupEncryption
import com.lattice.core.data.backup.BackupRows
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.ZipBackupTransfer
import com.lattice.core.data.backup.lock.BackupLock
import com.lattice.core.data.backup.lock.ExportLocks
import com.lattice.core.data.backup.lock.StoredBackupEncryption
import com.lattice.core.data.photos.PhotoFiles
import com.lattice.core.data.photos.PhotoKeyStore
import com.lattice.core.data.photos.PhotoMaintenance
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.PhotoSwap
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.SystemAppClock
import com.lattice.features.journal.form.EntryFormViewModel
import com.lattice.features.journal.form.FormStart
import com.lattice.features.settings.encryption.EncryptionPurpose
import com.lattice.features.settings.encryption.EncryptionViewModel
import com.lattice.reminders.CheckInReminderWorker
import com.lattice.reminders.DigestWorker
import com.lattice.reminders.ReminderScheduler
import com.lattice.reminders.ReminderStore
import java.io.File
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.annotation.KoinInternalApi
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.koin.test.verify.definition
import org.koin.test.verify.injectedParameters
import org.koin.test.verify.verify

class AppKoinGraphTest {
    /**
     * Only what is supplied at runtime is whitelisted for every definition: the Android Context,
     * WorkManager's WorkerParameters and the ViewModel factory's SavedStateHandle. The File, String
     * and function parameters of the photo classes are declared per class: their definitions pass
     * them (a path, a lambda or a default), so a new class needing one still fails here.
     * (A suspend lambda compiles to Function1: it takes the continuation.)
     */
    @OptIn(org.koin.core.annotation.KoinExperimentalAPI::class)
    @Test
    fun everyModuleVerifies() {
        module { includes(allModules) }.verify(
            extraTypes = listOf(Context::class, WorkerParameters::class, SavedStateHandle::class),
            injections = injectedParameters(
                definition<PhotoFiles>(File::class),
                definition<PhotoSwap>(File::class, Function1::class),
                definition<PhotoKeyStore>(File::class, String::class),
                definition<PhotoMaintenance>(Function1::class),
                definition<ZipBackupTransfer>(Function0::class, Function1::class, BackupLock::class),
                definition<StoredBackupEncryption>(File::class, BackupLock::class),
                definition<EncryptionViewModel>(EncryptionPurpose::class),
                definition<EntryFormViewModel>(FormStart::class),
            ),
        )
    }

    /** The photo and backup-transfer bindings are declared (verify() above checks their dependencies resolve). */
    @OptIn(KoinInternalApi::class)
    @Test
    fun photoAndBackupTransferDefinitionsAreDeclared() {
        val app = koinApplication { modules(allModules) }
        try {
            val defs = app.koin.instanceRegistry.instances.values.map { it.beanDefinition }
            val types = defs.flatMap { listOf(it.primaryType) + it.secondaryTypes }
            assertTrue(PhotoStore::class in types)
            assertTrue(BackupTransfer::class in types)
            assertTrue(BackupRows::class in types)
            assertTrue(BackupEncryption::class in types)
            assertTrue(ExportLocks::class in types)
            assertTrue(PhotoMaintenance::class in types)
        } finally {
            app.close()
        }
    }

    @Test fun noDuplicateDefinitions() {
        koinApplication {
            allowOverride(false)
            modules(allModules)
        }.close()
    }

    @Test fun appClockIsTheSystemClock() {
        val app = koinApplication { modules(allModules) }
        try {
            assertSame(SystemAppClock, app.koin.get<AppClock>())
        } finally {
            app.close()
        }
    }

    /** The reminder definitions are declared (verify() above checks their dependencies resolve). */
    @OptIn(KoinInternalApi::class)
    @Test
    fun reminderDefinitionsAreDeclared() {
        val app = koinApplication { modules(allModules) }
        try {
            val defs = app.koin.instanceRegistry.instances.values.map { it.beanDefinition }
            val store = defs.first { it.primaryType == ReminderStore::class }
            assertTrue(ReminderSettings::class in store.secondaryTypes)
            assertTrue(SuggestionSettings::class in store.secondaryTypes)
            assertTrue(defs.any { it.primaryType == ReminderScheduler::class })
            assertTrue(defs.any { it.primaryType == DigestWorker::class })
            assertTrue(defs.any { it.primaryType == CheckInReminderWorker::class })
        } finally {
            app.close()
        }
    }
}
