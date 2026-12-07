package com.lattice.di

import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.SystemAppClock
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.work.WorkerParameters
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.reminders.CheckInReminderWorker
import com.lattice.reminders.DigestWorker
import com.lattice.reminders.ReminderScheduler
import com.lattice.reminders.ReminderStore
import org.koin.core.annotation.KoinInternalApi
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.koin.test.verify.verify

class AppKoinGraphTest {
    /** PhotoStore has no Android binding until AndroidPhotoStore lands (photos plan, Task 3). SavedStateHandle is supplied by Koin's ViewModel factory at creation, not by a definition. */
    @OptIn(org.koin.core.annotation.KoinExperimentalAPI::class)
    @Test fun everyModuleVerifies() {
        module { includes(allModules) }.verify(extraTypes = listOf(Context::class, WorkerParameters::class, SavedStateHandle::class, PhotoStore::class))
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
    @Test fun reminderDefinitionsAreDeclared() {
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
