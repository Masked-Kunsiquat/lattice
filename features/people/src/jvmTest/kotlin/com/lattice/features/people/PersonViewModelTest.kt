package com.lattice.features.people

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.WithPerson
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
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class PersonViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var vm: PersonViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock)
        people = PeopleRepository(db, journal, clock)
        vm = PersonViewModel(people)
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        scope.cancel()
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun create(name: String, handle: String): Long =
        (await { people.create(name, handle) } as DataResult.Success).data

    @Test fun duplicateHandleShowsError() {
        create("Sam", "sam")
        val alex = create("Alex", "alex")
        vm.open(alex)
        vm.save("Alex", "sam") { }
        assertEquals(EditError.HandleTaken, await { vm.editError.first { it != null } })
    }

    // Validation is pure and runs before any repository call, so no person needs to exist: the id
    // is never looked up and the error is set synchronously.
    @Test fun blankNameIsInvalid() {
        vm.open(1L)
        vm.save("  ", "alex") { }
        assertEquals(EditError.InvalidName, vm.editError.value)
    }

    @Test fun tabsSeparateWithFromMentioned() {
        val sam = create("Sam", "sam")
        await { journal.saveCheckIn(CheckInDraft(Mood(0.5, null), emptyList(), listOf(WithPerson(sam, null)), "")) }
        await { journal.saveEntry(null, EntryDraft("thinking of @sam", null, Instant.parse("2026-12-03T09:00:00Z"))) }
        vm.open(sam)
        val page = await { vm.state.first { (it.page?.withHistory?.size == 1) && (it.page.mentionedIn.size == 1) } }.page
        assertNotNull(page)
        assertEquals(1, page.withHistory.size)
        assertEquals(1, page.mentionedIn.size)
        assertEquals(LocalDate(2026, 12, 4), page.lastWith)
    }

    @Test fun saveRenamesAndKeepsOldHandleAsAlias() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        var saved = false
        vm.save("Samuel", "samuel") { saved = true }
        val s = await { vm.state.first { it.page?.person?.displayName == "Samuel" } }
        assertEquals(listOf("samuel", "sam"), s.page!!.handles.map { it.handle })
        assertEquals(true, saved)
        assertNull(vm.editError.value)
    }

    @Test fun renameToOwnCurrentHandleSucceeds() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        var saved = false
        vm.save("Samuel", "sam") { saved = true }
        val s = await { vm.state.first { it.page?.person?.displayName == "Samuel" } }
        assertEquals(listOf("sam"), s.page!!.handles.map { it.handle })
        assertEquals(true, saved)
        assertNull(vm.editError.value)
    }

    @Test fun renameBackToOldAliasSucceeds() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        vm.save("Sam", "samuel") { }
        await { vm.state.first { it.page?.handles?.firstOrNull()?.handle == "samuel" } }
        var saved = false
        vm.save("Sam", "sam") { saved = true }
        val s = await { vm.state.first { it.page?.handles?.firstOrNull()?.handle == "sam" } }
        assertEquals(listOf("sam", "samuel"), s.page!!.handles.map { it.handle })
        assertEquals(true, saved)
        assertNull(vm.editError.value)
    }

    @Test fun archiveFromPageMovesToArchivedSection() {
        val sam = create("Sam", "sam")
        val list = PeopleListViewModel(people)
        list.state.onEach { }.launchIn(scope)
        vm.open(sam)
        await { vm.state.first { it.page != null } }
        vm.setArchived(true)
        val s = await { list.state.first { it.archived.size == 1 } }
        assertEquals(0, s.active.size)
        assertEquals("Sam", s.archived.single().displayName)
    }

    @Test fun deleteLeavesNoPage() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        await { vm.state.first { it.page != null } }
        vm.delete()
        await { vm.state.first { it.loaded && it.page == null } }
    }
}
