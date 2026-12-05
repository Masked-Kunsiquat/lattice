package com.lattice.di

import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.SystemAppClock
import android.content.Context
import com.lattice.features.settings.NotificationAccess
import androidx.work.WorkerParameters
import org.junit.Assert.assertSame
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.koin.test.verify.verify

class AppKoinGraphTest {
    @OptIn(org.koin.core.annotation.KoinExperimentalAPI::class)
    @Test fun everyModuleVerifies() {
        module { includes(allModules) }.verify(extraTypes = listOf(Context::class, WorkerParameters::class, NotificationAccess::class))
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
}
