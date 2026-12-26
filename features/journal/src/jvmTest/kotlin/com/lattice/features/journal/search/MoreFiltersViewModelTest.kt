package com.lattice.features.journal.search

import androidx.lifecycle.SavedStateHandle
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.search.DateRange
import com.lattice.core.data.search.MoodRange
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.SearchRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.journal.TestViewModels
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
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
import kotlinx.serialization.json.Json

private val ANY_DAY = DateRange(LocalDate(2020, 1, 1), LocalDate(2030, 12, 31))
private val MOODY = MoodRange(Face.AWFUL, Face.GREAT)

@OptIn(ExperimentalCoroutinesApi::class)
class MoreFiltersViewModelTest {
    private val now = Instant.parse("2026-12-10T12:00:00Z")
    private val clock = FixedAppClock(now)
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var search: SearchRepository
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        people = PeopleRepository(db, journal, clock)
        search = SearchRepository(db, journal)
    }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun handleFor(f: SearchFilter) = SavedStateHandle(mapOf(MORE_FILTERS_ARG to Json.encodeToString(f)))

    private fun vm(handle: SavedStateHandle): MoreFiltersViewModel =
        vms.track(MoreFiltersViewModel(handle, search, people, TrackerRepository(db), clock)).also { it.state.onEach { }.launchIn(scope) }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun <T> ok(r: DataResult<T>): T = (r as DataResult.Success).data

    private fun entry(text: String, minutesAgo: Int = 0): Long =
        await { ok(journal.saveEntry(null, EntryDraft(text, null, now - minutesAgo.minutes))) }

    private fun MoreFiltersViewModel.settled(check: (MoreFiltersUiState) -> Boolean): MoreFiltersUiState =
        await { state.first { check(it) } }

    @Test fun countFollowsTheDraft() {
        entry("Walked the dog")
        entry("Dog park", 5)
        val v = vm(handleFor(SearchFilter(text = "dog")))
        assertEquals(2, v.settled { it.count == 2 }.count)
        v.edit { it.copy(mood = MOODY) }
        // Never the old count beside the new draft.
        assertEquals(null, v.state.value.count.takeIf { v.state.value.draft.mood == MOODY && it == 2 })
        assertEquals(0, v.settled { it.count == 0 }.count)
        v.edit { it.copy(mood = null, dates = ANY_DAY) }
        assertEquals(2, v.settled { it.count == 2 && it.draft.dates == ANY_DAY }.count)
    }

    @Test fun anEditShowsAtOnceWithoutWaitingForACount() {
        entry("Walked the dog")
        val v = vm(handleFor(SearchFilter(text = "dog")))
        // Straight away: no count, people or trackers query has finished yet.
        v.edit { it.copy(mood = MOODY) }
        assertEquals(MOODY, v.state.value.draft.mood)
    }

    @Test fun emptyDraftHasNoCount() {
        entry("Walked the dog")
        val v = vm(handleFor(SearchFilter(dates = ANY_DAY)))
        v.settled { it.count == 1 }
        v.clear()
        val s = v.settled { it.draft.isEmpty }
        assertEquals(null, s.count)
    }

    @Test fun clearKeepsText() {
        val v = vm(handleFor(SearchFilter(text = "walk", dates = ANY_DAY)))
        v.clear()
        assertEquals(SearchFilter(text = "walk"), v.settled { it.draft.dates == null }.draft)
    }

    @Test fun draftSurvivesProcessDeath() {
        val handle = handleFor(SearchFilter(text = "walk"))
        val first = vm(handle)
        first.edit { it.copy(mood = MOODY) }
        first.settled { it.draft.mood == MOODY }
        val again = vm(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertEquals(SearchFilter(text = "walk", mood = MOODY), again.settled { true }.draft)
    }

    @Test fun aBrokenArgumentStartsEmpty() {
        val v = vm(SavedStateHandle(mapOf(MORE_FILTERS_ARG to "{not json")))
        assertEquals(SearchFilter(), v.settled { true }.draft)
    }

    @Test fun aFailedCountSaysSo() {
        entry("Walked the dog")
        // The search index gone: the count's query fails.
        await { db.useWriterConnection { it.execSQL("DROP TABLE entries_fts") } }
        val s = vm(handleFor(SearchFilter(text = "dog"))).settled { it.countFailed }
        assertEquals(null, s.count)
    }

    @Test fun offersTrackersPlacesAndContexts() {
        entry("Bench ~park +work")
        val s = vm(handleFor(SearchFilter())).settled { it.trackers.isNotEmpty() && it.places.isNotEmpty() }
        assertEquals(listOf("park"), s.places)
        assertEquals(listOf("work"), s.contexts)
        assertEquals(12, s.trackers.size)
    }
}
