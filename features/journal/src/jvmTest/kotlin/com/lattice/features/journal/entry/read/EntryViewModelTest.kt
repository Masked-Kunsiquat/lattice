package com.lattice.features.journal.entry.read

import com.lattice.core.data.testing.InMemoryPhotoStore
import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.db.testing.withWriterHeld
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.time.FixedAppClock
import kotlinx.datetime.TimeZone
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.journal.TestViewModels
import com.lattice.features.journal.english
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class EntryViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var memory: PersonMemoryRepository
    private lateinit var vm: EntryViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val viewModels = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        people = PeopleRepository(db, journal, clock)
        memory = PersonMemoryRepository(db, clock)
        vm = viewModels.track(
            EntryViewModel(journal, people, memory, clock, ScriptedSuggester(), FakeSuggestionSettings(false), ReadyNano, SavedStateHandle()),
        )
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        viewModels.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun until(pred: (EntryUiState) -> Boolean) = await { vm.state.first(pred) }

    private fun <T> ok(result: DataResult<T>): T = (result as DataResult.Success).data

    private fun create(name: String, handle: String): Long = ok(await { people.create(name, handle) })

    private fun entry(text: String): Long =
        ok(await { journal.saveEntry(null, EntryDraft(text, null, Instant.parse("2026-12-04T09:00:00Z"))) })

    @Test fun loadsSentencesAndOrdersEntryPeopleFirst() {
        val alex = create("Alex", "alex")
        val sam = create("Sam", "sam")
        val zoe = create("Zoe", "zoe")
        val id = entry("Lunch with @zoe. She starts a new job Monday!\nGood day.")
        vm.open(id, suggest = false)
        val s = until { it.loaded && it.people.isNotEmpty() && it.categories.isNotEmpty() }
        assertEquals(listOf("Lunch with @zoe.", "She starts a new job Monday!", "Good day."), s.sentences)
        assertEquals(zoe, s.people.first().id)
        assertEquals(setOf(alex, sam, zoe), s.people.map { it.id }.toSet())
        assertEquals(listOf("Notes", "Likes", "Dislikes"), s.categories.map { it.name })
        assertFalse(s.suggest)
    }

    @Test fun withPeopleComeBeforeMentionedAndHiddenCategoriesAreLeftOut() {
        create("Alex", "alex")
        val sam = create("Sam", "sam")
        val zoe = create("Zoe", "zoe")
        val dislikes = await { memory.categories().first() }.first { it.builtinKey == "dislikes" }
        ok(await { memory.setCategoryHidden(dislikes.id, true) })
        val id = ok(await { journal.saveCheckIn(CheckInDraft(Mood(0.5, null), emptyList(), listOf(WithPerson(sam, null)), "Saw @zoe too.")) })
        vm.open(id, suggest = false)
        val s = until { it.loaded && it.people.size == 3 && it.categories.isNotEmpty() }
        assertEquals(listOf(sam, zoe), s.people.take(2).map { it.id })
        assertEquals(listOf("Notes", "Likes"), s.categories.map { it.name })
    }

    @Test fun loadsNamesAndContactModes() {
        val sam = create("Sam", "sam")
        val id = ok(await { journal.saveCheckIn(CheckInDraft(Mood(0.5, null), emptyList(), listOf(WithPerson(sam, ContactMode.IN_PERSON)), "Lunch.")) })
        vm.open(id, suggest = false)
        // The entry is published together with its names and modes, never before them.
        val s = until { it.loaded }
        assertEquals("Sam", s.names["sam"])
        assertEquals(mapOf(sam to ContactMode.IN_PERSON), s.contactModes)
        assertEquals(LocalDate(2026, 12, 4), s.today)
    }

    @Test fun todayIsReadAgainOnRefresh() {
        val clock = object : AppClock {
            var at = Instant.parse("2026-12-04T23:59:00Z")
            override fun now() = at
            override fun timeZone() = TimeZone.UTC
        }
        val id = entry("Late.")
        val late = viewModels.track(
            EntryViewModel(journal, people, memory, clock, ScriptedSuggester(), FakeSuggestionSettings(false), ReadyNano, SavedStateHandle()),
        )
        late.state.onEach { }.launchIn(scope)
        late.open(id, suggest = false)
        assertEquals(LocalDate(2026, 12, 4), await { late.state.first { it.loaded } }.today)
        clock.at = Instant.parse("2026-12-05T00:01:00Z")
        late.refreshToday()
        assertEquals(LocalDate(2026, 12, 5), late.state.value.today)
    }

    @Test fun missingEntryIsNotFound() {
        vm.open(999, suggest = false)
        assertTrue(until { it.loaded }.notFound)
    }

    @Test fun saveToWritesDetailWithSourceEntry() {
        val sam = create("Sam", "sam")
        val id = entry("@sam loves figs. Rainy.")
        vm.open(id, suggest = false)
        val s = until { it.loaded && it.categories.isNotEmpty() }
        val likes = s.categories.first { it.name == "Likes" }
        vm.saveTo("@sam loves figs.", sam, SaveTarget.Category(likes.id, likes.name), "  loves figs ")
        assertEquals("Saved to Sam · Likes", until { it.message != null }.message.english())
        val details = await { memory.memory(sam).first() }.categories.first { it.category.id == likes.id }.details
        assertEquals(1, details.size)
        assertEquals("loves figs", details.single().text)
        assertEquals(id, details.single().sourceEntryId)
        vm.messageShown()
        assertEquals(null, vm.state.value.message)
    }

    @Test fun saveToGiftIdea() {
        val sam = create("Sam", "sam")
        val id = entry("@sam wants a red scarf.")
        vm.open(id, suggest = false)
        until { it.loaded && it.people.isNotEmpty() }
        vm.saveTo("@sam wants a red scarf.", sam, SaveTarget.GiftIdea, "A red scarf")
        assertEquals("Saved to Sam · Gift idea", until { it.message != null }.message.english())
        val gifts = await { memory.memory(sam).first() }.openGifts
        assertEquals(listOf("A red scarf"), gifts.map { it.text })
        assertEquals(null, gifts.single().occasion)
    }

    @Test fun blankTextIsNotSaved() {
        val sam = create("Sam", "sam")
        val id = entry("@sam.")
        vm.open(id, suggest = false)
        until { it.loaded && it.people.isNotEmpty() }
        vm.saveTo("@sam.", sam, SaveTarget.GiftIdea, "   ")
        assertEquals("Write something to remember.", until { it.message != null }.message.english())
        assertTrue(await { memory.memory(sam).first() }.openGifts.isEmpty())
    }

    @Test fun aSecondSaveForTheSameSentenceIsRefusedWhileTheFirstWrites() {
        val sam = create("Sam", "sam")
        val zoe = create("Zoe", "zoe")
        val sentence = "@sam wants a red scarf."
        val id = entry("$sentence @zoe too.")
        vm.open(id, suggest = false)
        until { it.loaded && it.people.size == 2 }
        // Hold the writer so the first save waits (a reopened sheet submits meanwhile).
        val results = java.util.Collections.synchronizedList(mutableListOf<Boolean>())
        db.withWriterHeld {
            vm.saveTo(sentence, sam, SaveTarget.GiftIdea, "A red scarf") { results += it }
            assertTrue(SaveRequest.Sentence(sam, sentence) in vm.state.value.savesInFlight)
            vm.saveTo(sentence, sam, SaveTarget.GiftIdea, "A red scarf") { results += it }
            assertEquals(listOf(false), results) // refused at once
            // Another person is another request.
            vm.saveTo(sentence, zoe, SaveTarget.GiftIdea, "A red scarf") { results += it }
        }
        until { it.savesInFlight.isEmpty() }
        await { while (results.size < 3) delay(10) }
        assertEquals(listOf(false, true, true), results.toList())
        assertEquals(listOf("A red scarf"), await { memory.memory(sam).first() }.openGifts.map { it.text })
        assertEquals(listOf("A red scarf"), await { memory.memory(zoe).first() }.openGifts.map { it.text })

        // Once the first has finished, the same request may save again.
        vm.saveTo(sentence, sam, SaveTarget.GiftIdea, "A blue scarf") { results += it }
        await { while (results.size < 4) delay(10) }
        assertEquals(true, results.last())
    }
}
