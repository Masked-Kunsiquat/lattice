package com.lattice.features.people

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.PeopleSort
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.testing.InMemoryAppearanceSettings
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class PeopleListViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var people: PeopleRepository
    private lateinit var relationships: RelationshipRepository
    private lateinit var clock: FixedAppClock
    private lateinit var vm: PeopleListViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val viewModels = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
        db = inMemoryLatticeDatabase()
        people = PeopleRepository(db, JournalRepository(db, clock, InMemoryPhotoStore()), clock)
        relationships = RelationshipRepository(db)
        vm = viewModels.track(PeopleListViewModel(people, relationships, SavedStateHandle(), clock))
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        viewModels.clear(scope)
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

    @Test fun labelFilterNarrowsList() {
        await { people.create("Sam", "sam") }
        val jo = (await { people.create("Jo", "jo") } as DataResult.Success).data
        val all = await { vm.state.first { it.active.size == 2 && it.labels.isNotEmpty() } }
        assertEquals(listOf("Family", "Friend", "Work"), all.labels.map { it.name })
        assertEquals(null, all.labelFilter)
        val friend = all.labels.first { it.name == "Friend" }
        await { relationships.setPersonLabels(jo, setOf(friend.id)) }

        vm.setLabelFilter(friend.id)
        val filtered = await { vm.state.first { it.labelFilter == friend.id && it.active.size == 1 } }
        assertEquals("Jo", filtered.active.single().displayName)

        vm.setLabelFilter(null)
        assertEquals(2, await { vm.state.first { it.labelFilter == null && it.active.size == 2 } }.active.size)
    }

    private fun seedThree(): Triple<Long, Long, Long> {
        val sam = (await { people.create("Sam Lee", "sam") } as DataResult.Success).data
        val ann = (await { people.create("Lee Ann", "leeann") } as DataResult.Success).data
        val alex = (await { people.create("Alex Park", "apark") } as DataResult.Success).data
        await { vm.state.first { it.active.size == 3 } }
        return Triple(sam, ann, alex)
    }

    private fun names(s: PeopleListUiState) = s.active.map { it.displayName }.sorted()

    @Test fun searchNarrowsByNameWordAndHandle() {
        seedThree()
        vm.setSearch("lee")
        assertEquals(listOf("Lee Ann", "Sam Lee"), names(await { vm.state.first { it.searching && it.active.size == 2 } }))
        vm.setSearch("@apa")
        assertEquals(listOf("Alex Park"), names(await { vm.state.first { it.searching && it.active.size == 1 } }))
        for (text in listOf("sam lee", "lee sam", "  Sam  ")) {
            vm.setSearch(text)
            val s = await { vm.state.first { it.searching && it.active.size == 1 && it.active.single().displayName == "Sam Lee" } }
            assertEquals(listOf("Sam Lee"), names(s))
        }
        vm.setSearch("am")
        val none = await { vm.state.first { it.searching && it.active.isEmpty() } }
        assertTrue(none.anyone)
    }

    @Test fun blankOrBareAtIsNoSearch() {
        seedThree()
        for (text in listOf("   ", "@")) {
            vm.setSearch(text)
            val s = await { vm.state.first { it.active.size == 3 } }
            assertFalse(s.searching)
        }
    }

    @Test fun searchCombinesWithTheLabelFilter() {
        val (sam, ann, _) = seedThree()
        val labels = await { vm.state.first { it.labels.isNotEmpty() } }.labels
        val friend = labels.first { it.name == "Friend" }
        await { relationships.setPersonLabels(sam, setOf(friend.id)) }
        assertTrue(ann != sam)
        vm.setLabelFilter(friend.id)
        vm.setSearch("lee")
        val s = await { vm.state.first { it.labelFilter == friend.id && it.searching && it.active.size == 1 } }
        assertEquals(listOf("Sam Lee"), names(s))
    }

    @Test fun searchShowsArchivedMatches() {
        val (_, ann, _) = seedThree()
        await { people.setArchived(ann, true) }
        vm.setSearch("lee")
        val s = await { vm.state.first { it.searching && it.archived.size == 1 } }
        assertEquals(listOf("Sam Lee"), names(s))
        assertEquals("Lee Ann", s.archived.single().displayName)
    }

    @Test fun aRestoredSearchNeverHidesEveryone() {
        seedThree()
        vm.setSearch("zzz")
        val s = await { vm.state.first { it.searching && it.active.isEmpty() && it.archived.isEmpty() } }
        assertTrue(s.anyone)
    }

    @Test fun searchSurvivesRecreation() {
        seedThree()
        val handle = SavedStateHandle()
        val first = viewModels.track(PeopleListViewModel(people, relationships, handle, clock))
        first.setSearch("ale")
        val second = viewModels.track(PeopleListViewModel(people, relationships, handle, clock))
        second.state.onEach { }.launchIn(scope)
        assertEquals("ale", second.search.value)
        val s = await { second.state.first { it.searching && it.loaded } }
        assertEquals(listOf("Alex Park"), names(s))
    }

    @Test fun searchWordsCleansTheText() {
        assertEquals(listOf("Sam", "lee"), searchWords(" @Sam  lee "))
        assertEquals(emptyList(), searchWords("@"))
    }

    /** #199: the order is stored, so another screen (the check-in's picker) opens with it. */
    @Test fun theChosenSortIsRemembered() {
        seedThree()
        val settings = InMemoryAppearanceSettings()
        val first = viewModels.track(PeopleListViewModel(people, relationships, SavedStateHandle(), clock, settings))
        first.state.onEach { }.launchIn(scope)
        first.setSort(PeopleSort.NAME_ZA)
        await { first.state.first { it.sort == PeopleSort.NAME_ZA && it.active.size == 3 } }
        val second = viewModels.track(PeopleListViewModel(people, relationships, SavedStateHandle(), clock, settings))
        second.state.onEach { }.launchIn(scope)
        val s = await { second.state.first { it.active.size == 3 } }
        assertEquals(listOf("Sam Lee", "Lee Ann", "Alex Park"), s.active.map { it.displayName })
    }

    @Test fun aSortThatCantBeStoredStillSorts() {
        seedThree()
        val settings = InMemoryAppearanceSettings().apply { failSaves = true }
        val list = viewModels.track(PeopleListViewModel(people, relationships, SavedStateHandle(), clock, settings))
        list.state.onEach { }.launchIn(scope)
        list.setSort(PeopleSort.NAME_AZ)
        val s = await { list.state.first { it.sort == PeopleSort.NAME_AZ && it.active.size == 3 } }
        assertEquals(listOf("Alex Park", "Lee Ann", "Sam Lee"), s.active.map { it.displayName })
        // A choice stored since, by the check-in's picker say, wins over it (CodeRabbit, #200).
        settings.failSaves = false
        await { settings.setPeopleSort(PeopleSort.NAME_ZA) }
        await { list.state.first { it.sort == PeopleSort.NAME_ZA } }
        // For good: storing the order it was made over does not bring it back.
        await { settings.setPeopleSort(PeopleSort.RECENT) }
        val back = await { list.state.first { it.sort != PeopleSort.NAME_ZA } }
        assertEquals(PeopleSort.RECENT, back.sort)
    }

    @Test fun todayIsTheClocksDay() {
        assertEquals(LocalDate(2026, 12, 4), vm.state.value.today)
    }
}
