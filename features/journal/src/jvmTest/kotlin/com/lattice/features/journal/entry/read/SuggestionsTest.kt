package com.lattice.features.journal.entry.read

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.lattice.core.ai.GIFT_IDEA
import com.lattice.core.ai.GroundedSuggestion
import com.lattice.core.ai.MAX_PEOPLE
import com.lattice.core.ai.MAX_SENTENCES
import com.lattice.core.ai.OnDeviceAiException
import com.lattice.core.ai.RawSuggestion
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.journal.TestViewModels
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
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
        journal = JournalRepository(db, clock)
        people = PeopleRepository(db, journal, clock)
        memory = PersonMemoryRepository(db, clock)
    }

    @AfterTest fun tearDown() {
        viewModels.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun newVm(enabled: Boolean = true, saved: SavedStateHandle = SavedStateHandle()): EntryViewModel {
        val vm = viewModels.track(EntryViewModel(journal, people, memory, clock, suggester, FakeSuggestionSettings(enabled), ReadyNano, saved))
        vm.state.onEach { }.launchIn(scope)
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
        assertFalse(vm.state.value.suggest)
    }

    @Test fun noSuggestionsWhenDisabled() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        val vm = newVm(enabled = false)
        val s = vm.openReady(id, suggest = true)
        assertEquals(0, suggester.requests.size)
        assertFalse(s.showFindDetails)
        assertFalse(s.canFindDetails)
        assertFalse(vm.state.value.suggest)
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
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
        assertEquals("Saved to Sam · Likes", vm.until { it.message != null }.message)
        val saved = details(sam).single()
        assertEquals("loves figs", saved.text)
        assertEquals(id, saved.sourceEntryId)
        assertEquals(likesId(), saved.categoryId)
        assertEquals(listOf("plays chess"), (vm.state.value.card as SuggestionCardState.Ready).perPerson.single().items.map { it.text })

        // Dismissing the last row hides the card and saves nothing.
        val second = (vm.state.value.card as SuggestionCardState.Ready).perPerson.single().items.single()
        vm.dismissSuggestion(sam, second)
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
        assertEquals(1, details(sam).size)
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
        assertEquals("Saved to Sam · Gift idea", vm.until { it.message != null }.message)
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
        assertEquals("Couldn't save. Please try again.", vm.until { it.message != null }.message)
        val card = vm.ready()
        val restored = card.perPerson.single().items.single()
        assertEquals(GroundedSuggestion(0, "figs", "Likes"), restored)
        assertEquals(SaveTarget.GiftIdea, card.chosen[sam to restored])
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
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = CoroutineScope(Dispatchers.IO).launch {
            db.useWriterConnection { held.complete(Unit); release.await() }
        }
        await { held.await() }
        vm.saveSuggestion(sam, item, item.text, vm.target(item.category))
        vm.dismissCard()
        release.complete(Unit)
        assertEquals("Couldn't save. Please try again.", vm.until { it.message != null }.message)
        assertEquals(SuggestionCardState.Hidden, vm.state.value.card)
        await { holder.join() }
    }

    @Test fun failureShowsReasonAndKeepsEntry() {
        create("Sam", "sam")
        val id = entry("@sam loves figs.")
        suggester.answer = { throw OnDeviceAiException(OnDeviceAiException.Reason.REQUEST_TOO_LARGE) }
        val vm = newVm()
        vm.openReady(id)
        vm.findDetails()
        val failed = vm.until { it.card is SuggestionCardState.Failed }.card as SuggestionCardState.Failed
        assertEquals(OnDeviceAiException.Reason.REQUEST_TOO_LARGE.userMessage, failed.message)
        assertNotNull(await { journal.item(id).first() })

        // Any other exception shows the generic message; Try again runs it again.
        suggester.answer = { error("boom") }
        vm.findDetails()
        val again = vm.until { it.card is SuggestionCardState.Failed && suggester.requests.size == 2 }.card
        assertEquals(SuggestionCardState.Failed(OnDeviceAiException.Reason.FAILED.userMessage), again)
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
}
