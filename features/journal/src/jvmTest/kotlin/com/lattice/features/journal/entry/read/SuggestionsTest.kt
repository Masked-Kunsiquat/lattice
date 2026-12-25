package com.lattice.features.journal.entry.read

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.ai.GIFT_IDEA
import com.lattice.core.ai.GroundedSuggestion
import com.lattice.core.ai.MAX_PEOPLE
import com.lattice.core.ai.MAX_SENTENCES
import com.lattice.core.ai.NanoInitResult
import com.lattice.core.ai.NanoInitializer
import com.lattice.core.ai.OnDeviceAiException
import com.lattice.core.ai.RawSuggestion
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.getDatabaseBuilder
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.db.testing.withWriterHeld
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.journal.TestViewModels
import com.lattice.features.journal.english
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalCoroutinesApi::class)
class SuggestionsTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var memory: PersonMemoryRepository
    private val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val viewModels = TestViewModels()
    private val suggester = ScriptedSuggester()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        people = PeopleRepository(db, journal, clock)
        memory = PersonMemoryRepository(db, clock)
    }

    /** File databases a test opened (closed after the ViewModels), and their directories. */
    private val fileDbs = mutableListOf<LatticeDatabase>()
    private val tempDirs = mutableListOf<java.io.File>()

    @AfterTest fun tearDown() {
        viewModels.clear(scope)
        db.close()
        fileDbs.forEach { it.close() }
        tempDirs.forEach { it.deleteRecursively() }
        Dispatchers.resetMain()
    }

    private fun newVm(
        enabled: Boolean = true,
        saved: SavedStateHandle = SavedStateHandle(),
        settings: FakeSuggestionSettings = FakeSuggestionSettings(enabled),
        nano: NanoInitializer = ReadyNano,
        journal: JournalRepository = this.journal,
        people: PeopleRepository = this.people,
        memory: PersonMemoryRepository = this.memory,
        resumed: Boolean = true,
    ): EntryViewModel {
        val vm = viewModels.track(EntryViewModel(journal, people, memory, clock, suggester, settings, nano, saved))
        vm.state.onEach { }.launchIn(scope)
        // As the read destination does on its first ON_RESUME.
        if (resumed) vm.resumeSuggestions()
        return vm
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun EntryViewModel.until(pred: (EntryUiState) -> Boolean) = await { state.first(pred) }

    private fun EntryViewModel.ready() =
        until { it.card is SuggestionCardState.Ready }.card as SuggestionCardState.Ready

    /** Opens [id] and waits until the entry, its categories and the Nano check are in. */
    private fun EntryViewModel.openReady(id: Long, suggest: Boolean = false): EntryUiState {
        open(id, suggest)
        return until { it.loaded && it.categories.isNotEmpty() && it.suggestionsEnabled != null && it.nano != NanoReadiness.CHECKING }
    }

    /** The card's target for a category name, as the row would start with it. */
    private fun EntryViewModel.target(name: String): SaveTarget = assertNotNull(defaultTarget(name, state.value.saveTargets))

    /** Makes every insert into [table] fail, as a full disk or a broken database would. */
    private fun failInserts(table: String) = await {
        db.useWriterConnection { c ->
            c.execSQL("CREATE TRIGGER fail_$table BEFORE INSERT ON $table BEGIN SELECT RAISE(ABORT, 'no'); END")
        }
    }

    private fun <T> ok(result: DataResult<T>): T = (result as DataResult.Success).data

    private fun create(name: String, handle: String): Long = ok(await { people.create(name, handle) })

    private fun entry(text: String): Long =
        ok(await { journal.saveEntry(null, EntryDraft(text, null, Instant.parse("2026-12-04T09:00:00Z"))) })

    private fun likesId(): Long = await { memory.categories().first() }.first { it.builtinKey == "likes" }.id

    private fun details(personId: Long) =
        await { memory.memory(personId).first() }.categories.flatMap { it.details }

    @Test fun suggestOnSaveRunsOnceWhenEnabled() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val vm = newVm()
        vm.open(id, suggest = true)
        vm.ready()
        assertEquals(1, suggester.requests.size)
        // No race: suggestHandled() clears the flag before the search that makes the card starts.
        assertFalse(vm.state.value.suggest)

        // A second ViewModel for the same back-stack entry (process death, restored back stack)
        // gets the same saved state and the same route flag, and must not run it again.
        val saved = SavedStateHandle()
        val first = newVm(saved = saved)
        first.open(id, suggest = true)
        first.ready()
        assertEquals(2, suggester.requests.size)
        val rebuilt = newVm(saved = saved)
        val s = rebuilt.openReady(id, suggest = true)
        assertFalse(s.suggest)
        assertEquals(SuggestionCardState.Hidden, s.card)
        assertEquals(2, suggester.requests.size)
    }

    @Test fun editSaveAsksAgain() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        assertEquals(0, suggester.requests.size)
        vm.requestSuggest()
        vm.ready()
        assertEquals(1, suggester.requests.size)
        // No race: suggestHandled() clears the flag before the search that makes the card starts.
        assertFalse(vm.state.value.suggest)
    }

    @Test fun noSuggestionsWhenDisabled() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        val vm = newVm(enabled = false)
        vm.openReady(id, suggest = true)
        // The flag is dropped right after the update that made it decidable, on that update's thread:
        // wait for it rather than reading the state once (times out if it is never dropped).
        val s = vm.until { !it.suggest }
        assertEquals(0, suggester.requests.size)
        assertFalse(s.showFindDetails)
        assertFalse(s.canFindDetails)
        assertEquals(SuggestionCardState.Hidden, s.card)
    }

    @Test fun capsPeopleAndSentences() {
        val handles = listOf("ann", "bob", "cat", "dan", "eve")
        handles.forEach { create(it.replaceFirstChar(Char::uppercase), it) }
        val text = buildString {
            append(handles.joinToString(" ") { "@$it" }).append(" came.")
            for (i in 1 until 60) append(" Line $i is here.")
        }
        val id = entry(text)
        suggester.answer = { r ->
            listOf(
                RawSuggestion(45, null, "Notes"), // past the 40 sentences sent: dropped
                RawSuggestion(39, null, "Notes"),
                RawSuggestion(1, null, "Notes"),
                RawSuggestion(2, null, "Notes"),
                RawSuggestion(3, null, "Notes"), // a 4th kept suggestion: over the per-person cap
            )
        }
        val vm = newVm()
        val s = vm.openReady(id)
        assertEquals(60, s.sentences.size)
        vm.findDetails()
        val card = vm.ready()
        assertEquals(MAX_PEOPLE, suggester.requests.size)
        assertTrue(suggester.requests.all { it.sentences == s.sentences.take(MAX_SENTENCES) })
        assertEquals(s.entry!!.mentioned.take(3).map { it.displayName }, suggester.requests.map { it.personName })
        assertEquals(listOf("Notes", "Likes", "Dislikes", GIFT_IDEA), suggester.requests.first().categories)
        card.perPerson.forEach { p ->
            assertEquals(listOf(39, 1, 2), p.items.map { it.sentenceIndex })
        }
    }

    @Test fun withPeopleAskedBeforeMentioned() {
        create("Zoe", "zoe")
        val sam = create("Sam", "sam")
        val id = ok(await { journal.saveCheckIn(CheckInDraft(Mood(0.5, null), emptyList(), listOf(WithPerson(sam, null)), "Saw @zoe too.")) })
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        vm.until { it.card != SuggestionCardState.Loading }
        assertEquals(listOf("Sam", "Zoe"), suggester.requests.map { it.personName })
    }

    @Test fun inventedSuggestionDropped() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = {
            listOf(RawSuggestion(0, "loves dates", "Likes"), RawSuggestion(0, "loves figs", "likes"))
        }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val items = vm.ready().perPerson.single().items
        // The category comes back in the request's spelling.
        assertEquals(listOf(GroundedSuggestion(0, "loves figs", "Likes")), items)
    }

    @Test fun existingDetailNotSuggestedAgain() {
        val sam = create("Sam", "sam")
        ok(await { memory.addDetail(sam, likesId(), "Loves figs") })
        val id = entry("@sam loves figs. @sam plays chess.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes"), RawSuggestion(1, "plays chess", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        assertEquals(listOf("plays chess"), vm.ready().perPerson.single().items.map { it.text })
    }

    @Test fun saveWritesDetailWithSourceAndRemovesRow() {
        val sam = create("Sam", "sam")
        val id = entry("@sam loves figs. @sam plays chess.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes"), RawSuggestion(1, "plays chess", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val first = vm.ready().perPerson.single().items.first()
        vm.saveSuggestion(sam, first, first.text, vm.target(first.category))
        assertEquals("Saved to Sam · Likes", vm.until { it.message != null }.message.english())
        val saved = details(sam).single()
        assertEquals("loves figs", saved.text)
        assertEquals(id, saved.sourceEntryId)
        assertEquals(likesId(), saved.categoryId)
        // No race: a save's message is its last update, after the card.
        assertEquals(listOf("plays chess"), (vm.state.value.card as SuggestionCardState.Ready).perPerson.single().items.map { it.text })

        // Dismissing the last row hides the card and saves nothing.
        val second = (vm.state.value.card as SuggestionCardState.Ready).perPerson.single().items.single()
        vm.dismissSuggestion(sam, second)
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
        assertEquals(1, details(sam).size)
    }

    @Test fun suggestionsAreShownRendered() {
        val sam = create("Sam", "sam")
        val id = entry("@sam likes #coffee at ~the_market.")
        suggester.answer = { listOf(RawSuggestion(0, "likes #coffee at ~the_market", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val row = vm.ready().perPerson.single().items.single()
        assertEquals("likes coffee at the market", row.text)
        vm.saveSuggestion(sam, row, row.text, vm.target(row.category))
        vm.until { it.message != null }
        assertEquals(listOf("likes coffee at the market"), details(sam).map { it.text })
    }

    @Test fun suggestionsThatRenderAlikeOrToAKnownDetailAreDropped() {
        val sam = create("Sam", "sam")
        ok(await { memory.addDetail(sam, likesId(), "likes the market") })
        val id = entry("@sam likes #coffee and ~the_market. Sam likes coffee.")
        suggester.answer = {
            listOf(
                RawSuggestion(0, "likes #coffee", "Likes"),
                RawSuggestion(1, "likes coffee", "Likes"),
                RawSuggestion(0, "likes ~the_market", "Likes"),
            )
        }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        // "likes #coffee" and "likes coffee" show alike: one row. "likes ~the_market" shows as a detail Sam already has.
        assertEquals(listOf("likes coffee"), vm.ready().perPerson.single().items.map { it.text })
    }

    @Test fun doubleTapSaveWritesOneDetail() {
        val sam = create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val item = vm.ready().perPerson.single().items.single()
        vm.saveSuggestion(sam, item, item.text, vm.target(item.category))
        vm.saveSuggestion(sam, item, item.text, vm.target(item.category))
        vm.until { it.message != null }
        assertEquals(1, details(sam).size)
    }

    @Test fun editThenSaveWritesEditedText() {
        val sam = create("Sam", "sam")
        val id = entry("@sam loves figs and dates.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs and dates", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val item = vm.ready().perPerson.single().items.single()
        vm.saveSuggestion(sam, item, "  Figs  ", vm.target(item.category))
        vm.until { it.message != null }
        assertEquals(listOf("Figs"), details(sam).map { it.text })
        // No race: the message is the last update (a save's, or "nothing found"), after the card.
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
    }

    @Test fun changeCategoryToGiftIdeaWritesGift() {
        val sam = create("Sam", "sam")
        val id = entry("@sam wants a red scarf.")
        suggester.answer = { listOf(RawSuggestion(0, "a red scarf", "Notes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val item = vm.ready().perPerson.single().items.single()
        vm.saveSuggestion(sam, item, item.text, SaveTarget.GiftIdea)
        assertEquals("Saved to Sam · Gift idea", vm.until { it.message != null }.message.english())
        assertEquals(listOf("a red scarf"), await { memory.memory(sam).first() }.openGifts.map { it.text })
        assertTrue(details(sam).isEmpty())
    }

    @Test fun aUserCategoryNamedGiftIdeaSavesADetail() {
        val sam = create("Sam", "sam")
        val giftCategory = ok(await { memory.addCategory(GIFT_IDEA) })
        val id = entry("@sam wants a red scarf.")
        suggester.answer = { listOf(RawSuggestion(0, "a red scarf", "Notes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val item = vm.ready().perPerson.single().items.single()
        vm.saveSuggestion(sam, item, item.text, SaveTarget.Category(giftCategory, GIFT_IDEA))
        vm.until { it.message != null }
        assertEquals(listOf(giftCategory), details(sam).map { it.categoryId })
        assertTrue(await { memory.memory(sam).first() }.openGifts.isEmpty())
    }

    @Test fun aFailedSavePutsTheRowBackWithTheSubmittedEdits() {
        val sam = create("Sam", "sam")
        val id = entry("@sam loves figs and dates.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs and dates", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val item = vm.ready().perPerson.single().items.single()
        failInserts("gifts")
        vm.saveSuggestion(sam, item, "figs", SaveTarget.GiftIdea)
        assertEquals("Couldn't save. Please try again.", vm.until { it.message != null }.message.english())
        val card = vm.ready()
        val restored = card.perPerson.single().items.single()
        assertEquals(GroundedSuggestion(0, "figs", "Likes"), restored)
        assertEquals(SaveTarget.GiftIdea, card.chosen[sam to restored])
    }

    @Test fun anEmptySearchDoesNotReplaceAWaitingSaveError() {
        val sam = create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val item = vm.ready().perPerson.single().items.single()
        failInserts("person_details")
        vm.saveSuggestion(sam, item, item.text, vm.target(item.category))
        vm.until { it.message != null }
        // Not shown yet when a new search comes back empty: the failure is what the user must see.
        suggester.answer = { emptyList() }
        vm.findDetails()
        vm.until { it.card == SuggestionCardState.Hidden }
        assertEquals("Couldn't save. Please try again.", vm.state.value.message.english())
    }

    @Test fun aFailedSaveDoesNotBringBackADismissedCard() {
        val sam = create("Sam", "sam")
        val id = entry("@sam loves figs. @sam plays chess.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes"), RawSuggestion(1, "plays chess", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val item = vm.ready().perPerson.single().items.first()
        failInserts("person_details")
        // Hold the writer so the save waits; dismiss the card meanwhile; then let the save fail.
        db.withWriterHeld {
            vm.saveSuggestion(sam, item, item.text, vm.target(item.category))
            vm.dismissCard()
        }
        assertEquals("Couldn't save. Please try again.", vm.until { it.message != null }.message.english())
        // No race: the message is the last update (a save's, or "nothing found"), after the card.
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
    }

    @Test fun failureShowsReasonAndKeepsEntry() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { throw OnDeviceAiException(OnDeviceAiException.Reason.REQUEST_TOO_LARGE) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val failed = vm.until { it.card is SuggestionCardState.Failed }.card as SuggestionCardState.Failed
        assertEquals(
            "This entry is too long for suggestions. You can still save details by long-pressing a sentence.",
            failed.message.english(),
        )
        assertNotNull(await { journal.item(id).first() })

        // Any other exception shows the generic message; Try again runs it again.
        suggester.answer = { error("boom") }
        vm.findDetails()
        val again = vm.until { it.card is SuggestionCardState.Failed && suggester.requests.size == 2 }.card
        assertEquals("Couldn't find details this time. Try again.", (again as SuggestionCardState.Failed).message.english())
    }

    @Test fun allEmptyHidesCard() {
        create("Sam", "sam")
        create("Zoe", "zoe")
        val id = entry("@sam and @zoe had lunch.")
        suggester.answer = { listOf(RawSuggestion(0, "invented words", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val s = vm.until { it.card != SuggestionCardState.Loading }
        assertEquals(2, suggester.requests.size)
        assertEquals(SuggestionCardState.Hidden, s.card)
        // The card said "Finding details…": an empty answer says so instead of just vanishing.
        assertEquals("No details found.", vm.until { it.message != null }.message.english())
    }

    @Test fun anEntryWithNoPeopleSaysNothingWasFound() {
        create("Sam", "sam")
        val id = entry("Quiet day at home.")
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        assertEquals("No details found.", vm.until { it.message != null }.message.english())
        assertEquals(0, suggester.requests.size)
        // No race: the message is the last update (a save's, or "nothing found"), after the card.
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
    }

    @Test fun renamingSomeoneKeepsAReadyCard() {
        create("Sam", "sam")
        val zoe = create("Zoe", "zoe")
        val id = entry("@sam and @zoe love figs.")
        suggester.answer = { listOf(RawSuggestion(0, "love figs", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val ready = vm.ready()
        // Same handle, new name: the people now sort the other way round, the entry is the same.
        ok(await { people.rename(zoe, "Alex", "zoe") })
        vm.until { s -> s.people.any { it.displayName == "Alex" } }
        await { delay(100) }
        val kept = vm.state.value.card as SuggestionCardState.Ready
        assertEquals(ready.perPerson.map { it.person.id to it.items }, kept.perPerson.map { it.person.id to it.items })
        // The kept card shows the new name.
        assertEquals(listOf("Sam", "Alex"), kept.perPerson.map { it.person.displayName })
    }

    @Test fun aRenameDuringTheSearchShowsTheNewName() {
        val sam = create("Sam", "sam")
        val id = entry("@sam loves figs.")
        val gate = CompletableDeferred<Unit>()
        suggester.answer = {
            gate.await()
            listOf(RawSuggestion(0, "loves figs", "Likes"))
        }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        await { while (suggester.requests.isEmpty()) delay(10) }
        ok(await { people.rename(sam, "Alex", "sam") })
        vm.until { s -> s.people.any { it.displayName == "Alex" } }
        gate.complete(Unit)
        assertEquals(listOf("Alex"), vm.ready().perPerson.map { it.person.displayName })
    }

    @Test fun aRowPutBackAfterARenameShowsTheNewName() {
        // Two instances on one file, as in aFailedSaveOfTheLastRowDoesNotComeBackAfterTheEntryChanged:
        // the save writes through `first` (held, then failing), the rename goes through `second`.
        val dir = kotlin.io.path.createTempDirectory("lattice-entry").toFile().also { tempDirs += it }
        val file = java.io.File(dir, "lattice.db")
        val first = getDatabaseBuilder(file).build().also { fileDbs += it }
        val firstMemory = PersonMemoryRepository(first, clock)
        await { firstMemory.categories().first() }
        val second = getDatabaseBuilder(file).build().also { fileDbs += it }
        val secondJournal = JournalRepository(second, clock, InMemoryPhotoStore())
        val secondPeople = PeopleRepository(second, secondJournal, clock)
        val sam = ok(await { secondPeople.create("Sam", "sam") })
        val id = ok(await { secondJournal.saveEntry(null, EntryDraft("@sam loves figs.", null, Instant.parse("2026-12-04T09:00:00Z"))) })
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val vm = newVm(journal = secondJournal, people = secondPeople, memory = firstMemory)
        vm.openReady(id)
        vm.findDetails()
        val item = vm.ready().perPerson.single().items.single()
        await {
            first.useWriterConnection { c -> c.execSQL("CREATE TRIGGER fail_details BEFORE INSERT ON person_details BEGIN SELECT RAISE(ABORT, 'no'); END") }
        }

        first.withWriterHeld {
            vm.saveSuggestion(sam, item, item.text, vm.target(item.category))
            ok(await { secondPeople.rename(sam, "Alex", "sam") })
            vm.until { s -> s.people.any { it.displayName == "Alex" } }
        }
        assertEquals("Couldn't save. Please try again.", vm.until { it.message != null }.message.english())
        assertEquals(listOf("Alex"), vm.ready().perPerson.map { it.person.displayName })
    }

    @Test fun leavingTheScreenCancelsTheCall() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        val cancelled = CompletableDeferred<Boolean>()
        suggester.answer = {
            try {
                awaitCancellation()
            } catch (e: CancellationException) {
                cancelled.complete(true)
                throw e
            }
        }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        assertIs<SuggestionCardState.Loading>(vm.state.value.card)
        await { while (suggester.requests.isEmpty()) delay(10) }
        await { vm.viewModelScope.coroutineContext.job.cancelAndJoin() }
        assertTrue(await { cancelled.await() })
    }

    @Test fun dismissCardHides() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        vm.ready()
        vm.dismissCard()
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
    }

    private fun edit(id: Long, text: String) =
        ok(await { journal.saveEntry(id, EntryDraft(text, null, Instant.parse("2026-12-04T09:00:00Z"))) })

    @Test fun editSaveThenAskAgainReadsTheEditedText() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        val vm = newVm()
        vm.openReady(id)
        // The editor has saved; the read view is asked again before (or after) its flow re-emits.
        edit(id, "@sam plays chess. @sam wins.")
        vm.requestSuggest()
        vm.until { it.card != SuggestionCardState.Loading && suggester.requests.isNotEmpty() }
        assertEquals(listOf("@sam plays chess.", "@sam wins."), suggester.requests.single().sentences)
    }

    @Test fun resultForAnEntryThatChangedMeanwhileIsDropped() {
        val sam = create("Sam", "sam")
        val id = entry("@sam loves figs.")
        val cards = mutableListOf<SuggestionCardState>()
        suggester.answer = {
            // The entry is edited while the model runs.
            journal.saveEntry(id, EntryDraft("@sam plays chess.", null, Instant.parse("2026-12-04T09:00:00Z")))
            listOf(RawSuggestion(0, "loves figs", "Likes"))
        }
        val vm = newVm()
        vm.openReady(id)
        vm.state.onEach { cards += it.card }.launchIn(scope)
        vm.findDetails()
        vm.until { it.entry?.text == "@sam plays chess." && it.card == SuggestionCardState.Hidden }
        await { delay(200) }
        assertEquals(1, suggester.requests.size)
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
        assertTrue(cards.none { it is SuggestionCardState.Ready })
        assertTrue(details(sam).isEmpty())
        assertEquals(null, vm.state.value.message) // dropped, not "nothing found"
    }

    @Test fun changedEntryHidesAReadyCard() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        vm.ready()
        edit(id, "@sam plays chess.")
        vm.until { it.entry?.text == "@sam plays chess." && it.card == SuggestionCardState.Hidden }
        assertEquals(1, suggester.requests.size) // hidden, not re-run
    }

    /** A search that runs until it is cancelled, completing [cancelled] when it is. */
    private fun hangUntilCancelled(cancelled: CompletableDeferred<Boolean>) {
        suggester.answer = {
            try {
                awaitCancellation()
            } catch (e: CancellationException) {
                cancelled.complete(true)
                throw e
            }
        }
    }

    @Test fun findDetailsIsRefusedWhileSuggestionsAreOffOrNanoIsNotReady() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val off = newVm(enabled = false)
        off.openReady(id)
        off.findDetails()
        assertEquals(SuggestionCardState.Hidden, off.state.value.card)

        val unsupported = newVm(
            nano = object : NanoInitializer {
                override fun initNanoFlow() = flowOf(NanoInitResult.NotSupported)
            },
        )
        assertEquals(NanoReadiness.UNAVAILABLE, unsupported.openReady(id).nano)
        unsupported.findDetails()
        assertEquals(SuggestionCardState.Hidden, unsupported.state.value.card)
        assertEquals(0, suggester.requests.size)
    }

    @Test fun turningSuggestionsOffStopsASearchAndClosesTheCard() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        val cancelled = CompletableDeferred<Boolean>()
        hangUntilCancelled(cancelled)
        val settings = FakeSuggestionSettings(true)
        val vm = newVm(settings = settings)
        vm.openReady(id)
        vm.findDetails()
        await { while (suggester.requests.isEmpty()) delay(10) }
        await { settings.setEnabled(false) }
        assertTrue(await { cancelled.await() })
        assertEquals(SuggestionCardState.Hidden, vm.until { it.suggestionsEnabled == false }.card)

        // A failed card (with its Try again) closes too, and Try again then asks nothing.
        await { settings.setEnabled(true) }
        vm.until { it.nano == NanoReadiness.READY }
        suggester.answer = { throw OnDeviceAiException(OnDeviceAiException.Reason.BUSY) }
        vm.findDetails()
        vm.until { it.card is SuggestionCardState.Failed }
        await { settings.setEnabled(false) }
        assertEquals(SuggestionCardState.Hidden, vm.until { it.suggestionsEnabled == false }.card)
        val asked = suggester.requests.size
        vm.findDetails()
        assertEquals(asked, suggester.requests.size)
    }

    @Test fun pausingBeforeNanoIsReadyDropsTheWaitingSearch() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val nanoResults = MutableStateFlow<NanoInitResult>(NanoInitResult.Downloading(0))
        val vm = newVm(
            nano = object : NanoInitializer {
                override fun initNanoFlow() = nanoResults
            },
        )
        vm.open(id, suggest = true)
        vm.until { it.loaded && it.suggestionsEnabled != null && it.nano == NanoReadiness.CHECKING }
        vm.stopSuggestions()
        nanoResults.value = NanoInitResult.Success(4096)
        vm.until { it.nano == NanoReadiness.READY }
        await { delay(100) }
        assertEquals(0, suggester.requests.size)
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
        // Paused: Find details is refused too. Back on screen, it runs.
        vm.findDetails()
        assertEquals(0, suggester.requests.size)
        // Back on screen, the dropped request stays dropped; Find details runs.
        vm.resumeSuggestions()
        await { delay(100) }
        assertEquals(0, suggester.requests.size)
        vm.findDetails()
        vm.ready()
        assertEquals(1, suggester.requests.size)
    }

    @Test fun theRouteRequestWaitsForTheFirstResume() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        // Composed but not resumed yet (the destination is still STARTED).
        val vm = newVm(resumed = false)
        val s = vm.openReady(id, suggest = true)
        assertEquals(NanoReadiness.READY, s.nano)
        await { delay(100) }
        assertEquals(0, suggester.requests.size)
        assertTrue(vm.state.value.suggest)
        vm.resumeSuggestions()
        vm.ready()
        assertEquals(1, suggester.requests.size)
        // No race: suggestHandled() clears the flag before the search that makes the card starts.
        assertFalse(vm.state.value.suggest)
    }

    @Test fun anEditSaveWhilePausedRunsOnResume() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val vm = newVm()
        vm.openReady(id)
        // The editor is on top; the edit is saved and the read view asked again before it resumes.
        vm.stopSuggestions()
        vm.requestSuggest()
        await { delay(100) }
        assertEquals(0, suggester.requests.size)
        assertTrue(vm.state.value.suggest)
        vm.resumeSuggestions()
        vm.ready()
        assertEquals(1, suggester.requests.size)
    }

    @Test fun leavingTheScreenStopsASearchAndOffersTryAgain() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        val cancelled = CompletableDeferred<Boolean>()
        hangUntilCancelled(cancelled)
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        await { while (suggester.requests.isEmpty()) delay(10) }
        vm.stopSuggestions()
        assertTrue(await { cancelled.await() })
        assertEquals(
            "Suggestions only work while Lattice is open on screen.",
            (vm.state.value.card as SuggestionCardState.Failed).message.english(),
        )
        // Nothing restarts on its own; Try again does.
        await { delay(100) }
        assertEquals(1, suggester.requests.size)
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        vm.resumeSuggestions() // back on screen: Try again may run
        vm.findDetails()
        val ready = vm.ready()
        // A card that is not searching is left alone.
        vm.stopSuggestions()
        // The search may still be finishing its last step: stopSuggestions leaves a published card alone.
        assertEquals(ready, vm.state.value.card)
    }

    @Test fun aFailedSaveOfTheLastRowDoesNotComeBackAfterTheEntryChanged() {
        // Two instances on one file: the save writes through `first` (whose writer is held), the
        // entry is edited and observed through `second` meanwhile.
        val dir = kotlin.io.path.createTempDirectory("lattice-entry").toFile().also { tempDirs += it }
        val file = java.io.File(dir, "lattice.db")
        val first = getDatabaseBuilder(file).build().also { fileDbs += it }
        val firstMemory = PersonMemoryRepository(first, clock)
        await { firstMemory.categories().first() } // created and seeded before the second opens
        val second = getDatabaseBuilder(file).build().also { fileDbs += it }
        val secondJournal = JournalRepository(second, clock, InMemoryPhotoStore())
        val secondPeople = PeopleRepository(second, secondJournal, clock)
        val sam = ok(await { secondPeople.create("Sam", "sam") })
        val id = ok(await { secondJournal.saveEntry(null, EntryDraft("@sam loves figs.", null, Instant.parse("2026-12-04T09:00:00Z"))) })
        suggester.answer = { listOf(RawSuggestion(0, "loves figs", "Likes")) }
        val vm = newVm(journal = secondJournal, people = secondPeople, memory = firstMemory)
        vm.openReady(id)
        vm.findDetails()
        val item = vm.ready().perPerson.single().items.single()
        await {
            first.useWriterConnection { c -> c.execSQL("CREATE TRIGGER fail_details BEFORE INSERT ON person_details BEGIN SELECT RAISE(ABORT, 'no'); END") }
        }

        first.withWriterHeld {
            vm.saveSuggestion(sam, item, item.text, vm.target(item.category))
            assertEquals(SuggestionCardState.Hidden, vm.state.value.card) // the last row is out while it saves
            ok(await { secondJournal.saveEntry(id, EntryDraft("@sam plays chess.", null, Instant.parse("2026-12-04T09:00:00Z"))) })
            // The card is invalidated before the changed entry is published, so once the text is
            // seen the failed save below cannot put its row back.
            vm.until { it.entry?.text == "@sam plays chess." }
        }
        assertEquals("Couldn't save. Please try again.", vm.until { it.message != null }.message.english())
        // No race: the message is the last update (a save's, or "nothing found"), after the card.
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
    }

    @Test fun anUnreadableSettingCountsAsOff() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        val unreadable = object : SuggestionSettings {
            override val enabled: kotlinx.coroutines.flow.Flow<Boolean> = kotlinx.coroutines.flow.flow { throw IllegalStateException("unreadable") }
            override suspend fun setEnabled(enabled: Boolean) = Unit
        }
        val vm = viewModels.track(EntryViewModel(journal, people, memory, clock, suggester, unreadable, ReadyNano, SavedStateHandle()))
        vm.state.onEach { }.launchIn(scope)
        vm.resumeSuggestions()
        val s = vm.openReady(id, suggest = true)
        assertEquals(false, s.suggestionsEnabled)
        assertFalse(s.showFindDetails)
        assertEquals(0, suggester.requests.size)
    }
}
