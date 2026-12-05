package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Tracks the ViewModels a test makes. [clear] cancels their scopes (and the test's collecting
 * [scope]) and waits for them to finish, so no Room flow dispatches onto `Dispatchers.Main` after
 * `resetMain()` and leaks an uncaught exception into a later test. Call it in tearDown, before
 * closing the database and resetting Main.
 */
internal class TestViewModels {
    private val jobs = mutableListOf<Job>()

    fun <T : ViewModel> track(vm: T): T {
        jobs += vm.viewModelScope.coroutineContext.job
        return vm
    }

    fun clear(scope: CoroutineScope) {
        runBlocking {
            withTimeout(10_000) {
                scope.coroutineContext.job.cancelAndJoin()
                jobs.forEach { it.cancelAndJoin() }
            }
        }
    }
}
