package com.lattice.features.people.di

import com.lattice.core.data.repository.PeopleRepository
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify
import kotlin.test.Test

class PeopleKoinModuleTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test fun peopleModuleVerifies() {
        peopleModule.verify(extraTypes = listOf(PeopleRepository::class))
    }
}
