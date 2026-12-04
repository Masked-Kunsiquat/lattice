package com.lattice.di

import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.SystemAppClock
import org.junit.Assert.assertSame
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.test.verify.verify

class AppKoinGraphTest {
    @OptIn(org.koin.core.annotation.KoinExperimentalAPI::class)
    @Test fun everyModuleVerifies() {
        // Feature modules consume the repositories that dataModule provides.
        val provided = listOf(JournalRepository::class, PeopleRepository::class, TrackerRepository::class)
        allModules.forEach { it.verify(extraTypes = provided) }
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
