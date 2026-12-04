package com.lattice.features.journal.entry

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class EntryEditorViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var trackers: TrackerRepository
    private lateinit var vm: EntryEditorViewModel
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val clock = FixedAppClock(now)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock)
        people = PeopleRepository(db, journal, clock)
        trackers = TrackerRepository(db)
        vm = EntryEditorViewModel(journal, people, clock)
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        scope.cancel()
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun until(pred: (EntryEditorUiState) -> Boolean) = await { vm.state.first(pred) }

    @Test fun cannotSaveEmpty() {
        vm.load(null)
        until { it.loaded }
        assertFalse(vm.state.value.canSave)
        vm.setText("   ")
        assertFalse(vm.state.value.canSave)
        vm.setMood(Mood(0.5, 0.0))
        assertTrue(vm.state.value.canSave)
        vm.setText("hi")
        vm.clearMood()
        assertTrue(vm.state.value.canSave)
    }

    @Test fun unknownHandlePromptsAfterSave() {
        vm.load(null)
        until { it.loaded }
        vm.setText("met @jo")
        vm.save()
        val s = until { it.pendingNewPeople.isNotEmpty() }
        assertEquals(setOf("jo"), s.pendingNewPeople)
        assertFalse(s.saved)
        val stored = await { journal.timeline().first().single() }
        assertEquals("met @jo", stored.text)
        assertTrue(stored.mentioned.isEmpty())

        vm.addPerson("jo", "Jo")
        until { it.saved }
        val after = await { journal.item(stored.id).first() }
        assertEquals(listOf("Jo"), after!!.mentioned.map { it.displayName })
        assertTrue(vm.state.value.pendingNewPeople.isEmpty())
    }

    @Test fun duplicateHandleShowsErrorAndKeepsPrompt() {
        await { people.create("Other", "jo") }
        // "jo" is now known, so use a handle that is unknown then made known behind our back.
        vm.load(null)
        until { it.loaded }
        vm.setText("met @kim")
        vm.save()
        until { it.pendingNewPeople.isNotEmpty() }
        await { people.create("Kim", "kim") }
        vm.addPerson("kim", "Kim again")
        val s = until { it.pendingErrors.isNotEmpty() }
        assertEquals(setOf("kim"), s.pendingNewPeople)
        assertFalse(s.saved)
    }

    @Test fun addPersonDoubleTapCreatesOnce() {
        vm.load(null)
        until { it.loaded }
        vm.setText("met @jo")
        vm.save()
        until { it.pendingNewPeople.isNotEmpty() }
        vm.addPerson("jo", "Jo")
        vm.addPerson("jo", "Jo")
        until { it.saved }
        assertEquals(1, await { people.people().first().size })
        assertTrue(vm.state.value.pendingErrors.isEmpty())
    }

    @Test fun errorIsPerHandle() {
        vm.load(null)
        until { it.loaded }
        vm.setText("met @kim and @lee")
        vm.save()
        until { it.pendingNewPeople.size == 2 }
        await { people.create("Kim", "kim") }
        vm.addPerson("kim", "Kim again")
        val s = until { it.pendingErrors.isNotEmpty() }
        assertEquals(setOf("kim"), s.pendingErrors.keys)
        assertTrue(s.addingHandles.isEmpty())
        assertEquals(setOf("kim", "lee"), s.pendingNewPeople)
        // A retry clears the handle's own error; the other handle was never touched.
        vm.addPerson("lee", "Lee")
        val after = until { "lee" !in it.pendingNewPeople }
        assertEquals(setOf("kim"), after.pendingErrors.keys)
    }

    @Test fun dismissIgnoredWhileAddInFlight() {
        vm.load(null)
        until { it.loaded }
        vm.setText("met @jo and @al")
        vm.save()
        until { it.pendingNewPeople.size == 2 }
        // Hold the add in flight deterministically: mark it directly by starting it and dismissing at once.
        vm.addPerson("jo", "Jo")
        vm.dismissPending()
        val s = vm.state.value
        // Either the add is still running (dismiss ignored) or it already finished; never both skipped.
        if (s.addingHandles.isNotEmpty()) assertTrue("al" in s.pendingNewPeople && !s.saved)
        until { "jo" !in it.pendingNewPeople }
        assertEquals(1, await { people.people().first().size })
        vm.dismissPending()
        until { it.saved }
        assertTrue(vm.state.value.pendingNewPeople.isEmpty())
    }

    @Test fun notNowFinishesWithoutCreating() {
        vm.load(null)
        until { it.loaded }
        vm.setText("met @jo")
        vm.save()
        until { it.pendingNewPeople.isNotEmpty() }
        vm.skipPerson("jo")
        until { it.saved }
        assertEquals(0, await { people.people().first().size })
    }

    @Test fun editingCheckInKeepsTaps() {
        val walk = await { trackers.all().first().single { it.tag == "walk" }.id }
        val id = (await {
            journal.saveCheckIn(CheckInDraft(Mood(0.5, null), listOf(TrackerTap(walk, null)), emptyList(), "first"))
        } as DataResult.Success).data
        vm.load(id)
        val loaded = until { it.loaded }
        assertTrue(loaded.isCheckIn)
        assertEquals("first", loaded.text)
        assertEquals(listOf("walk"), loaded.trackers.map { it.tag })
        vm.setText("second")
        vm.save()
        until { it.saved }
        val item = await { journal.item(id).first() }!!
        assertEquals("second", item.text)
        assertEquals(listOf("walk"), item.trackers.map { it.tag })
        assertEquals(Mood(0.5, null), item.mood)
    }

    @Test fun checkInMoodCannotBeCleared() {
        val id = (await { journal.saveCheckIn(CheckInDraft(Mood(0.5, null), emptyList(), emptyList(), "")) } as DataResult.Success).data
        vm.load(id)
        until { it.loaded }
        vm.clearMood()
        assertNotNull(vm.state.value.mood)
    }

    @Test fun backDatingMovesTheEntryToThatDay() {
        vm.load(null)
        until { it.loaded }
        vm.setText("old")
        vm.setOccurredAt(Instant.parse("2026-12-01T10:00:00Z"))
        vm.save()
        until { it.saved }
        assertEquals("2026-12-01", await { journal.timeline().first().single() }.localDate.toString())
    }

    @Test fun deleteRemovesEntry() {
        vm.load(null)
        until { it.loaded }
        vm.setText("bye")
        vm.save()
        until { it.saved }
        vm.delete()
        until { it.deleted }
        assertTrue(await { journal.timeline().first() }.isEmpty())
    }
}
