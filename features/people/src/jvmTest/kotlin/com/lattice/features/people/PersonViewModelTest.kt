package com.lattice.features.people

import androidx.room.useWriterConnection
import androidx.room.execSQL
import com.lattice.core.data.insights.InsightsRepository
import com.lattice.core.data.insights.PersonLine
import com.lattice.core.data.testing.InMemoryPhotoStore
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
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CompletableDeferred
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
    private lateinit var memory: PersonMemoryRepository
    private lateinit var relationships: RelationshipRepository
    private lateinit var reminders: ReminderRepository
    private lateinit var vm: PersonViewModel
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val viewModels = TestViewModels()
    private val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        people = PeopleRepository(db, journal, clock)
        memory = PersonMemoryRepository(db, clock)
        relationships = RelationshipRepository(db)
        reminders = ReminderRepository(db, clock)
        vm = viewModels.track(PersonViewModel(people, memory, relationships, reminders, InsightsRepository(db), clock))
        vm.state.onEach { }.launchIn(scope)
        vm.moodLine.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        viewModels.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun create(name: String, handle: String): Long =
        (await { people.create(name, handle) } as DataResult.Success).data

    /** [n] daily check-ins at noon UTC ending [endDaysAgo] days before the clock's day, "with" [with], into [on]. */
    private fun checkIns(n: Int, endDaysAgo: Int, with: List<Long> = emptyList(), on: LatticeDatabase = db) = await {
        val noon = Instant.parse("2026-12-04T12:00:00Z")
        repeat(n) { k ->
            val at = noon - (endDaysAgo + n - 1 - k).days
            val draft = CheckInDraft(Mood(listOf(-0.5, 0.0, 0.5)[k % 3], null), emptyList(), with.map { WithPerson(it, null) }, "")
            assertIs<DataResult.Success<*>>(JournalRepository(on, FixedAppClock(at), InMemoryPhotoStore()).saveCheckIn(draft))
        }
    }

    /** Enough days on both sides for a line that is more than "not enough days". */
    private fun fullLine(sam: Long, on: LatticeDatabase = db) {
        checkIns(14, endDaysAgo = 20, with = listOf(sam), on = on)
        checkIns(14, endDaysAgo = 1, on = on)
    }

    private fun PersonLine.isFull() = this is PersonLine.Unclear || this is PersonLine.Holds

    /** The line is read on each resume (the first one is the open), so a new "with" day shows when you come back (#58). */
    @Test fun theMoodLineFollowsAResume() {
        val sam = create("Sam", "sam")
        checkIns(1, endDaysAgo = 30, with = listOf(sam))
        vm.open(sam)
        vm.refreshDay()
        assertIs<PersonLine.Thin>(await { vm.moodLine.first { it != PersonLine.None } })
        fullLine(sam)
        vm.refreshDay()
        assertTrue(await { vm.moodLine.first { it.isFull() } }.isFull())
    }

    /**
     * A failed read is an aside gone quiet: the line that showed goes away, and the page still loads.
     * The line reads from a second database that later loses a table (a dropped table under observed
     * flows breaks Room's tracker, so the page keeps the healthy one).
     */
    @Test fun aFailedReadShowsNoLine() {
        val sam = create("Sam", "sam")
        val broken = inMemoryLatticeDatabase()
        try {
            val brokenJournal = JournalRepository(broken, clock, InMemoryPhotoStore())
            assertEquals(sam, (await { PeopleRepository(broken, brokenJournal, clock).create("Sam", "sam") } as DataResult.Success).data)
            fullLine(sam, on = broken)
            val failing = viewModels.track(PersonViewModel(people, memory, relationships, reminders, InsightsRepository(broken), clock))
            failing.moodLine.onEach { }.launchIn(scope)
            failing.open(sam)
            failing.refreshDay()
            assertTrue(await { failing.moodLine.first { it.isFull() } }.isFull())
            await { broken.useWriterConnection { it.execSQL("DROP TABLE tracker_events") } }
            failing.refreshDay()
            assertEquals(PersonLine.None, await { failing.moodLine.first { it == PersonLine.None } })
            assertTrue(await { failing.state.first { it.loaded } }.page != null)
        } finally {
            broken.close()
        }
    }

    @Test fun duplicateHandleShowsError() {
        create("Sam", "sam")
        val alex = create("Alex", "alex")
        vm.open(alex)
        val answer = CompletableDeferred<Boolean>()
        vm.save("Alex", "sam") { answer.complete(it) }
        assertEquals(EditError.HandleTaken, await { vm.editError.first { it != null } })
        assertEquals(false, await { answer.await() })
    }

    // Validation is pure and runs before any repository call, so no person needs to exist: the id
    // is never looked up and the error is set synchronously.
    @Test fun blankNameIsInvalid() {
        vm.open(1L)
        var answer: Boolean? = null
        vm.save("  ", "alex") { answer = it }
        assertEquals(EditError.InvalidName, vm.editError.value)
        assertEquals(false, answer)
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
        // The callback runs on the save's own thread, after the state the test waits for.
        val saved = CompletableDeferred<Unit>()
        vm.save("Samuel", "samuel") { if (it) saved.complete(Unit) }
        val s = await { vm.state.first { it.page?.person?.displayName == "Samuel" } }
        assertEquals(listOf("samuel", "sam"), s.page!!.handles.map { it.handle })
        await { saved.await() }
        assertNull(vm.editError.value)
    }

    /**
     * A rename confirmed while an earlier one still runs (Cancel, reopen, Save) lands after it, so the last
     * name confirmed is the one kept. A guard: Room already queues these writes in order, so this passed
     * before the renames were serialized too.
     */
    @Test fun renamesLandInTheOrderTheyWereConfirmed() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        val first = CompletableDeferred<Boolean>()
        val second = CompletableDeferred<Boolean>()
        vm.save("Samuel", "sam") { first.complete(it) }
        vm.save("Sammy", "sam") { second.complete(it) }
        await { first.await() && second.await() }
        assertEquals("Sammy", await { vm.state.first { it.page?.person?.displayName == "Sammy" } }.page!!.person.displayName)
    }

    @Test fun renameToOwnCurrentHandleSucceeds() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        // The callback runs on the save's own thread, after the state the test waits for.
        val saved = CompletableDeferred<Unit>()
        vm.save("Samuel", "sam") { saved.complete(Unit) }
        val s = await { vm.state.first { it.page?.person?.displayName == "Samuel" } }
        assertEquals(listOf("sam"), s.page!!.handles.map { it.handle })
        await { saved.await() }
        assertNull(vm.editError.value)
    }

    @Test fun renameBackToOldAliasSucceeds() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        vm.save("Sam", "samuel") { }
        await { vm.state.first { it.page?.handles?.firstOrNull()?.handle == "samuel" } }
        // The callback runs on the save's own thread, after the state the test waits for.
        val saved = CompletableDeferred<Unit>()
        vm.save("Sam", "sam") { saved.complete(Unit) }
        val s = await { vm.state.first { it.page?.handles?.firstOrNull()?.handle == "sam" } }
        assertEquals(listOf("sam", "samuel"), s.page!!.handles.map { it.handle })
        await { saved.await() }
        assertNull(vm.editError.value)
    }

    @Test fun archiveFromPageMovesToArchivedSection() {
        val sam = create("Sam", "sam")
        val list = viewModels.track(PeopleListViewModel(people, relationships, androidx.lifecycle.SavedStateHandle(), clock))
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

    // --- Memory (Task 6) ---

    @Test fun stateCombinesPageMemoryRelationshipsAndTouch() {
        val sam = create("Sam", "sam")
        val jo = create("Jo", "jo")
        await { memory.addDate(sam, "Birthday", 3, 14, 1990, true, 3) }
        await { relationships.link(sam, jo, "mom", "child") }
        await { reminders.setStayInTouch(sam, 3) }
        vm.open(sam)
        val s = await {
            vm.state.first { it.memory?.dates?.isNotEmpty() == true && it.relationships?.links?.isNotEmpty() == true && it.stayInTouch != null }
        }
        assertEquals(true, s.loaded)
        assertEquals("Sam", s.page?.person?.displayName)
        val date = s.memory!!.dates.single()
        assertEquals(LocalDate(2027, 3, 14), date.next)
        assertEquals(37, date.turns)
        assertEquals(listOf("Notes", "Likes", "Dislikes"), s.memory.categories.map { it.category.name })
        assertEquals("mom", s.relationships!!.links.single().otherIs)
        assertEquals(3, s.stayInTouch!!.everyWeeks)
    }

    @Test fun addDetailAppearsInItsCategory() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        val likes = await { vm.state.first { it.memory != null } }.memory!!.categories.single { it.category.name == "Likes" }.category
        val saved = CompletableDeferred<Unit>()
        vm.addDetail(likes.id, "  spicy food ") { saved.complete(Unit) }
        val s = await { vm.state.first { st -> st.memory!!.categories.any { it.details.isNotEmpty() } } }
        val withDetails = s.memory!!.categories.filter { it.details.isNotEmpty() }
        assertEquals(listOf("Likes"), withDetails.map { it.category.name })
        assertEquals("spicy food", withDetails.single().details.single().text)
        await { saved.await() }
        assertNull(vm.message.value)
    }

    /**
     * A second Add while one is writing waits its turn and runs (#139): dropping it left its dialog
     * waiting with no answer. A double tap in one dialog is stopped by the page (DialogSavingTest).
     */
    @Test fun aSecondAddWaitsForTheFirst() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        val likes = await { vm.state.first { it.memory != null } }.memory!!.categories.single { it.category.name == "Likes" }.category
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        // Hold the writer so the first add is still pending when the second tap arrives;
        // otherwise a fast first write can finish before the second call and the test races.
        db.withWriterHeld {
            vm.addDetail(likes.id, "tea") { first.complete(Unit) }
            vm.addDetail(likes.id, "chai") { second.complete(Unit) }
        }
        await { first.await() }
        await { second.await() }
        val third = CompletableDeferred<Unit>()
        vm.addDetail(likes.id, "coffee") { third.complete(Unit) }
        await { third.await() }
        val texts = await { vm.state.first { st -> st.memory!!.categories.sumOf { it.details.size } >= 3 } }
            .memory!!.categories.flatMap { it.details }.map { it.text }
        assertEquals(setOf("tea", "chai", "coffee"), texts.toSet())
    }

    @Test fun failedAddClearsPending() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        await { vm.state.first { it.memory != null } }
        vm.addDate("Birthday", 2, 30, null, true, 3) { }
        await { vm.message.first { it != null } }
        val ok = CompletableDeferred<Unit>()
        vm.addDate("Birthday", 3, 9, null, true, 3) { ok.complete(Unit) }
        await { ok.await() }
    }

    /** #110: a failed archive and a failed unarchive each say which (the table is renamed so the write fails). */
    @Test fun archiveFailureSaysWhich() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        await { vm.state.first { it.memory != null } }
        await { db.useWriterConnection { it.execSQL("ALTER TABLE people RENAME TO people_gone") } }
        vm.setArchived(true)
        assertEquals("Could not archive.", await { vm.message.first { it != null } }.english())
        vm.clearMessage()
        vm.setArchived(false)
        assertEquals("Could not unarchive.", await { vm.message.first { it != null } }.english())
        await { db.useWriterConnection { it.execSQL("ALTER TABLE people_gone RENAME TO people") } }
    }

    @Test fun invalidDateShowsMessage() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        await { vm.state.first { it.memory != null } }
        // The dialog hears it did not save, so it can try again (#139).
        val saved = CompletableDeferred<Boolean>()
        vm.addDate("Birthday", 2, 30, null, true, 3) { saved.complete(it) }
        assertEquals("That day doesn't exist in that month.", await { vm.message.first { it != null } }.english())
        assertEquals(false, await { saved.await() })
    }

    @Test fun givenBeforeListsGivenGifts() {
        val sam = create("Sam", "sam")
        val gift = (await { memory.addGift(sam, "Board game", "Christmas") } as DataResult.Success).data
        await { memory.setGiftStatus(gift, com.lattice.core.data.db.GiftStatus.GIVEN) }
        vm.open(sam)
        assertEquals(listOf("Board game"), await { vm.givenBefore() })
    }

    // --- Relationships and stay in touch (Task 7) ---

    @Test fun relationshipActionsWriteAndShow() {
        val sam = create("Sam", "sam")
        val jo = create("Jo", "jo")
        create("Alex", "alex")
        vm.open(sam)
        val first = await { vm.state.first { it.loaded && it.allLabels.isNotEmpty() && it.others.size == 2 } }
        // Others are everyone but this person, for the link picker.
        assertEquals(listOf("Alex", "Jo"), first.others.map { it.displayName }.sorted())
        val family = first.allLabels.first { it.name == "Family" }
        val work = first.allLabels.first { it.name == "Work" }

        vm.setLabels(setOf(work.id, family.id))
        assertEquals(listOf("Family", "Work"), await { vm.state.first { it.relationships?.labels?.size == 2 } }.relationships!!.labels.map { it.name })

        val linked = CompletableDeferred<Unit>()
        vm.link(jo, "mom", "child") { linked.complete(Unit) }
        val link = await { vm.state.first { it.relationships?.links?.isNotEmpty() == true } }.relationships!!.links.single()
        await { linked.await() }
        assertEquals("mom" to "child", link.otherIs to link.personIs)

        vm.editLink(link.linkId, "stepmom", "child")
        await { vm.state.first { it.relationships?.links?.singleOrNull()?.otherIs == "stepmom" } }
        vm.unlink(link.linkId)
        await { vm.state.first { it.relationships?.links?.isEmpty() == true } }

        vm.setStayInTouch(4)
        assertEquals(4, await { vm.state.first { it.stayInTouch != null } }.stayInTouch!!.everyWeeks)
        vm.setStayInTouch(null)
        await { vm.state.first { it.stayInTouch == null } }
    }

    @Test fun selfLinkShowsMessage() {
        val sam = create("Sam", "sam")
        vm.open(sam)
        await { vm.state.first { it.loaded } }
        // The dialog hears it did not save, so it can try again (#139).
        val saved = CompletableDeferred<Boolean>()
        vm.link(sam, "friend", "friend") { saved.complete(it) }
        assertEquals("A person cannot be linked to themselves.", await { vm.message.first { it != null } }.english())
        assertEquals(false, await { saved.await() })
    }
}
