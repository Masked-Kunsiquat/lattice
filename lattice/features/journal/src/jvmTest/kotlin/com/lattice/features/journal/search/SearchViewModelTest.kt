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
import com.lattice.core.data.search.MeaningProgress
import com.lattice.core.data.search.MeaningRepository
import com.lattice.core.data.search.MoodRange
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.SearchRepository
import com.lattice.core.data.search.TrackerCondition
import com.lattice.core.data.search.TrackerTest
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.testing.await
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.ui.testing.TestViewModels
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import shared.base.result.DataResult
import shared.meaning.MEANING_SIZE
import shared.meaning.SharedTextModel
import shared.meaning.TextModel
import shared.meaning.TextModelSource

private val ANY_DAY = DateRange(LocalDate(2020, 1, 1), LocalDate(2030, 12, 31))
private val MOODY = MoodRange(Face.AWFUL, Face.GREAT)

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val now = Instant.parse("2026-12-10T12:00:00Z")
    private val clock = FixedAppClock(now)
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var search: SearchRepository
    private lateinit var meaning: MeaningRepository
    private val model = Weather()

    /** A model that knows one subject, the weather, by its words. */
    private class Weather : TextModelSource {
        override val id = "weather"
        var broken = false
        val open = MutableStateFlow(0)

        /** How often somebody wanted it open. */
        val asked = MutableStateFlow(0)

        override suspend fun open(): TextModel {
            asked.value++
            if (broken) error("This phone can't open it")
            open.value++
            return object : TextModel {
                override suspend fun read(text: String) =
                    FloatArray(MEANING_SIZE).also { n -> n[if (listOf("rain", "storm", "soaked").any { it in text.lowercase() }) 0 else 1] = 1f }

                override fun close() {
                    open.value--
                }
            }
        }
    }
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        people = PeopleRepository(db, journal, clock)
        search = SearchRepository(db, journal)
        meaning = MeaningRepository(db, journal, SharedTextModel(model))
    }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun vm(handle: SavedStateHandle = SavedStateHandle()): SearchViewModel =
        vms.track(SearchViewModel(handle, search, people, TrackerRepository(db), clock, journal, meaning)).also { it.state.onEach { }.launchIn(scope) }

    private fun <T> ok(r: DataResult<T>): T = (r as DataResult.Success).data

    private fun entry(text: String, minutesAgo: Int = 0): Long =
        await { ok(journal.saveEntry(null, EntryDraft(text, null, now - minutesAgo.minutes))) }

    private fun SearchViewModel.settled(check: (SearchUiState) -> Boolean): SearchUiState =
        await { state.first { it.phase != SearchUiState.Phase.LOADING && check(it) } }

    /** Insights opens search on a row's "with" side (#58): the route's filter is the starting one. */
    @Test fun aStartingFilterIsApplied() {
        val id = entry("Walked the dog")
        entry("Rainy afternoon", 5)
        val start = SearchFilter(text = "walk", dates = DateRange(clock.today(), clock.today()))
        val s = vm(SavedStateHandle(mapOf("filter" to Json.encodeToString(start)))).settled { it.results.isNotEmpty() }
        assertEquals(start, s.filter)
        assertEquals(listOf(id), s.results.map { it.item.id })
    }

    /** An Insights row's filter (a tracker condition and the span's dates) comes through the route whole. */
    @Test fun aTrackerFilterSurvivesTheRoute() {
        val start = SearchFilter(
            trackers = listOf(TrackerCondition(3, TrackerTest.Had), TrackerCondition(4, TrackerTest.AtLeast(7.5))),
            dates = DateRange(clock.today(), clock.today()),
        )
        assertEquals(start, vm(SavedStateHandle(mapOf("filter" to Json.encodeToString(start)))).state.value.filter)
    }

    /** After process death the screen's own filter (edited since) wins over the one it opened with. */
    @Test fun aSavedFilterWinsOverTheStartingOne() {
        val saved = SearchFilter(text = "rain")
        val handle = SavedStateHandle(mapOf("filter" to Json.encodeToString(SearchFilter(text = "walk")), SEARCH_FILTER_KEY to Json.encodeToString(saved)))
        assertEquals(saved, vm(handle).state.value.filter)
    }

    /** Related entries (#73) never hold one with the words, and change with the text. */
    @Test fun entriesCloseInMeaningAreASecondList() {
        val rain = entry("Rainy afternoon")
        val storm = entry("The storm soaked us", 5)
        await { ok(meaning.readNew()) }
        val v = vm()
        v.onScreenResumed()
        v.onText("rain")
        val s = v.settled { it.related.isNotEmpty() }
        assertEquals(listOf(rain), s.results.map { it.item.id })
        assertEquals(listOf(storm), s.related.map { it.item.id })
        assertEquals("The storm soaked us", s.related.single().text.text)
        v.onText("")
        assertTrue(v.settled { it.phase == SearchUiState.Phase.IDLE }.related.isEmpty())
    }

    /** An entry edited to have the words moves up: it is never in both lists. */
    @Test fun anEntryIsInOneListOnly() {
        val rain = entry("Rainy afternoon")
        val storm = entry("The storm soaked us", 5)
        await { ok(meaning.readNew()) }
        val v = vm()
        val both = mutableListOf<Long>()
        v.state.onEach { s -> both += s.results.map { it.item.id }.intersect(s.related.map { it.item.id }.toSet()) }.launchIn(scope)
        v.onScreenResumed()
        v.onText("rain")
        val before = v.settled { it.related.isNotEmpty() }
        assertEquals(listOf(storm), before.related.map { it.item.id })
        v.onScreenPaused()
        await { ok(journal.saveEntry(storm, EntryDraft("Rain and storm", null, now - 5.minutes))) }
        v.onScreenResumed()
        assertEquals(listOf(rain, storm), v.settled { it.results.size == 2 }.results.map { it.item.id })
        assertEquals(emptyList(), both)
    }

    @Test fun aLongBacklogIsCounted() {
        repeat(25) { entry("Day $it", it) }
        val v = vm()
        v.onScreenResumed()
        v.onText("rain")
        assertEquals(MeaningProgress(0, 25), v.settled { it.gettingReady != null }.gettingReady)
    }

    @Test fun theModelIsOpenOnlyWhileThereIsTextAndTheScreenIsInFront() {
        entry("Rainy afternoon")
        val v = vm()
        v.onScreenResumed()
        assertEquals(0, model.open.value)
        v.onText("rain")
        await { model.open.first { it == 1 } }
        v.onScreenPaused()
        await { model.open.first { it == 0 } }
        // What changes meanwhile doesn't open it either.
        entry("Another storm", 1)
        assertEquals(1, model.asked.value)
        v.onScreenResumed()
        await { model.open.first { it == 1 } }
        v.onText("...")
        await { model.open.first { it == 0 } }
    }

    /** Words still find their entries on a phone that can't open the model, and nothing waits for it. */
    @Test fun withoutTheModelSearchWorksAsBefore() {
        val rain = entry("Rainy afternoon")
        val storm = entry("The storm soaked us", 5)
        await { ok(meaning.readNew()) }
        repeat(25) { entry("Day $it", it + 10) }
        model.broken = true
        val before = model.asked.value
        val v = vm()
        v.onScreenResumed()
        v.onText("rain")
        await { model.asked.first { it > before } }
        assertEquals(listOf(rain), v.settled { it.results.isNotEmpty() }.results.map { it.item.id })
        val told = await { withTimeoutOrNull(500) { v.state.first { it.related.isNotEmpty() || it.gettingReady != null } } }
        assertEquals(null, told)

        // It is tried again when search comes back to the front, so a phone that was only short of memory gets them after all.
        model.broken = false
        v.onScreenPaused()
        v.onScreenResumed()
        assertTrue(storm in v.settled { it.related.isNotEmpty() }.related.map { it.item.id })
    }

    @Test fun emptyFilterIsIdle() {
        entry("Walked the dog")
        val s = vm().settled { true }
        assertEquals(SearchUiState.Phase.IDLE, s.phase)
        assertTrue(s.results.isEmpty())
    }

    @Test fun typingSearchesAfterTheDebounce() {
        val id = entry("Walked the dog")
        entry("Rainy afternoon", 5)
        val v = vm()
        v.onText("walk")
        val s = v.settled { it.results.isNotEmpty() }
        assertEquals(listOf(id), s.results.map { it.item.id })
        assertEquals(listOf(0..3), s.results.single().text.ranges)
    }

    @Test fun noMatchIsDoneAndEmpty() {
        entry("Walked the dog")
        val v = vm()
        v.onText("kayak")
        val s = v.settled { it.phase == SearchUiState.Phase.DONE }
        assertTrue(s.results.isEmpty())
    }

    @Test fun pagesOfFifty() {
        repeat(120) { entry("walk number $it", it) }
        val v = vm()
        v.onText("walk")
        assertEquals(50, v.settled { it.results.isNotEmpty() }.results.size)
        v.loadMore()
        assertEquals(100, v.settled { it.results.size > 50 }.results.size)
        v.loadMore()
        val s = v.settled { it.results.size > 100 }
        assertEquals(120, s.results.size)
        assertTrue(s.endReached)
        assertEquals(120, s.results.map { it.item.id }.toSet().size)
    }

    @Test fun refreshPastFiveHundredKeepsPaging() {
        repeat(560) { entry("walk $it", it) }
        val v = vm()
        v.onText("walk")
        v.settled { it.results.isNotEmpty() }
        while (v.state.value.results.size < 550) {
            val before = v.state.value.results.size
            v.loadMore()
            v.settled { it.results.size > before }
        }
        v.refresh()
        val s = v.settled { it.results.size == 500 }
        assertTrue(!s.endReached, "a capped reload is not the end")
    }

    @Test fun theFirstResumeIsTheOpeningLaterOnesRefresh() {
        entry("Walked the dog", 10)
        val v = vm()
        v.onText("dog")
        v.settled { it.results.size == 1 }
        entry("Dog park again")
        v.onScreenResumed()
        assertEquals(1, v.settled { true }.results.size)
        v.onScreenResumed()
        assertEquals(2, v.settled { it.results.size == 2 }.results.size)
    }

    @Test fun aResumeWithFiltersHandedBackDoesNotSearchTheOldFilter() {
        entry("Walked the dog", 10)
        val v = vm()
        v.onText("dog")
        v.settled { it.results.size == 1 }
        entry("Dog park again")
        v.onScreenResumed()
        // Back from More filters: its filter is about to replace this one, so the old one is not searched again.
        v.onScreenResumed(filtersHandedBack = true)
        assertEquals(1, v.settled { true }.results.size)
    }

    @Test fun aHandBackBeforeTheResumeSearchesOnce() {
        entry("Walked the dog", 10)
        val v = vm()
        v.onText("dog")
        v.settled { it.results.size == 1 }
        v.onScreenResumed()
        v.onScreenPaused()
        // The hand-back is taken (and its key cleared) before the screen resumes.
        v.takeHandBack(SearchFilter(text = "dog", dates = ANY_DAY))
        v.settled { it.filter.dates != null }
        entry("Dog park again")
        v.onScreenResumed()
        assertEquals(1, v.settled { true }.results.size, "the resume searched again")
        // A later return (from an entry) still refreshes.
        v.onScreenPaused()
        v.onScreenResumed()
        assertEquals(2, v.settled { it.results.size == 2 }.results.size)
    }

    @Test fun anUnchangedHandBackRetriesAFailedSearch() {
        entry("Walked the dog")
        val v = vm()
        v.onText("dog")
        v.settled { it.results.size == 1 }
        // The index moved away: the search fails. Moved back, only a new try can find the entry again.
        await { db.useWriterConnection { it.execSQL("ALTER TABLE entries_fts RENAME TO entries_fts_away") } }
        v.refresh()
        v.settled { it.failed }
        await { db.useWriterConnection { it.execSQL("ALTER TABLE entries_fts_away RENAME TO entries_fts") } }
        v.onScreenPaused()
        v.onScreenResumed(filtersHandedBack = true)
        v.takeHandBack(v.state.value.filter)
        // Checked by the outcome, not by catching LOADING: the state keeps only the latest value, so a
        // quick retry's LOADING can be skipped. Without a retry the search stays failed and this times out.
        val s = v.settled { !it.failed }
        assertEquals(1, s.results.size, "the failed search was not tried again")
    }

    @Test fun aNewFilterNeverShowsTheOldResults() {
        entry("Walked the dog")
        val v = vm()
        v.onText("dog")
        v.settled { it.results.size == 1 }
        val seen = mutableListOf<SearchUiState>()
        v.state.onEach { seen += it }.launchIn(scope)
        v.setFilter(SearchFilter(text = "dog", mood = MOODY))
        v.settled { it.filter.mood != null }
        assertTrue(seen.none { it.filter.mood != null && it.results.isNotEmpty() }, "the old filter's rows were shown under the new one")
    }

    @Test fun aFailedPageSaysSo() {
        repeat(60) { entry("walk $it", it) }
        val v = vm()
        v.onText("walk")
        v.settled { it.results.size == 50 }
        // The search index gone: the next page's query fails (people and places still read fine).
        await { db.useWriterConnection { it.execSQL("DROP TABLE entries_fts") } }
        v.loadMore()
        val s = v.settled { it.moreFailed }
        assertEquals(50, s.results.size)
    }

    @Test fun aPastedNoteIsCutToTheSearchCap() {
        val v = vm()
        v.onText("word ".repeat(5_000))
        assertEquals(SEARCH_TEXT_CAP, v.filterWithBoxText().text.length)
    }

    @Test fun moreFiltersGetsTheBoxTextBeforeTheDebounce() {
        val v = vm()
        v.onText("walk")
        assertEquals("walk", v.filterWithBoxText().text)
    }

    @Test fun filterSurvivesProcessDeath() {
        val id = entry("Walked the dog")
        val handle = SavedStateHandle()
        val first = vm(handle)
        first.onText("dog")
        first.settled { it.results.isNotEmpty() }
        val again = vm(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        val s = again.settled { it.results.isNotEmpty() }
        assertEquals("dog", s.filter.text)
        assertEquals(listOf(id), s.results.map { it.item.id })
    }

    @Test fun refreshSeesAnEntrySavedMeanwhile() {
        entry("Walked the dog", 10)
        val v = vm()
        v.onText("dog")
        v.settled { it.results.size == 1 }
        entry("Dog park again")
        v.refresh()
        assertEquals(2, v.settled { it.results.size == 2 }.results.size)
    }

    @Test fun suggestionsComeFromTheViewModelsPeople() {
        val mike = await { ok(people.create("Mike Ross", "mike")) }
        await { ok(people.create("Mira Calder", "mira")) }
        await { ok(people.setArchived(mike, true)) }
        val v = vm()
        v.settled { it.people.size == 2 }
        // The matching rules are PersonSuggestionsTest's; here the list is the one the view model loaded.
        assertEquals(listOf("Mira Calder", "Mike Ross"), v.suggestPeople("mi").map { it.displayName })
    }

    @Test fun onlyTheLastTextCounts() {
        val dog = entry("Walked the dog")
        entry("A quiet afternoon", 5)
        val v = vm()
        v.onText("a")
        v.onText("walk")
        val s = v.settled { it.filter.text == "walk" && it.phase == SearchUiState.Phase.DONE }
        assertEquals(listOf(dog), s.results.map { it.item.id })
    }

    @Test fun aChipAppliesAtOnceAndKeepsTheText() {
        val sam = await { ok(people.create("Sam Ito", "sam")) }
        val v = vm()
        v.onText("walk")
        v.setFilter(SearchFilter(people = listOf(PersonFilter(sam, PersonFilter.How.EITHER))))
        val s = v.settled { it.filter.people.isNotEmpty() }
        assertEquals("walk", s.filter.text)
    }

    /** Another page keeps the rows already highlighted: only its new rows are worked out. */
    @Test fun anotherPageReusesTheEarlierHighlights() {
        repeat(60) { entry("walk number $it", it) }
        val v = vm()
        v.onText("walk")
        val first = v.settled { it.results.isNotEmpty() }.results.first().text
        v.loadMore()
        val after = v.settled { it.results.size > 50 }.results.first().text
        assertSame(first, after)
    }

    /** A renamed person still shows under the new name in rows already loaded. */
    @Test fun aRenameRedoesTheHighlights() {
        val noor = await { ok(people.create("Noor Haddad", "noor")) }
        entry("Lunch with @noor")
        val v = vm()
        v.onText("lunch")
        assertEquals("Lunch with Noor Haddad", v.settled { it.results.isNotEmpty() }.results.single().text.text)
        await { ok(people.rename(noor, "Noor Ali", "noor")) }
        assertEquals("Lunch with Noor Ali", v.settled { it.results.singleOrNull()?.text?.text == "Lunch with Noor Ali" }.results.single().text.text)
    }

    /** Search rows show tokens as the timeline does (#129): a handle as its person's name. */
    @Test fun searchRowsRenderTokens() {
        await { ok(people.create("Noor Haddad", "noor")) }
        entry("Lunch with @noor")
        val v = vm()
        v.onText("noor")
        val s = v.settled { it.results.isNotEmpty() }
        assertEquals("Lunch with Noor Haddad", s.results.single().text.text)
        assertEquals(listOf(11..21), s.results.single().text.ranges)
    }
}
