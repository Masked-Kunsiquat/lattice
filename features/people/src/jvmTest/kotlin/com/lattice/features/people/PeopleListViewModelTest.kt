package com.lattice.features.people

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class PeopleListViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var people: PeopleRepository
    private lateinit var vm: PeopleListViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
        db = inMemoryLatticeDatabase()
        people = PeopleRepository(db, JournalRepository(db, clock), clock)
        vm = PeopleListViewModel(people)
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        scope.cancel()
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    @Test fun archivedSeparated() {
        await { people.create("Sam", "sam") }
        val alex = (await { people.create("Alex", "alex") } as DataResult.Success).data
        await { people.setArchived(alex, true) }
        val s = await { vm.state.first { it.active.size == 1 && it.archived.size == 1 } }
        assertEquals("Sam", s.active.single().displayName)
        assertEquals("Alex", s.archived.single().displayName)
    }

    @Test fun handleSuggestedFromName() {
        assertEquals("zoëann", suggestHandle("Zoë Ann"))
        assertEquals("obrien", suggestHandle("O'Brien"))
    }

    @Test fun createReportsTakenHandle() {
        await { people.create("Sam", "sam") }
        vm.create("Other Sam", "sam") { }
        assertEquals(EditError.HandleTaken, await { vm.editError.first { it != null } })
    }
}
