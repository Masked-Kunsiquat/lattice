package com.lattice.features.journal.entry

import androidx.lifecycle.SavedStateHandle
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.MomentLine
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import com.lattice.features.journal.TestViewModels
import com.lattice.features.journal.english
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.saving.SaveMarker
import com.lattice.features.journal.timeline.composer.composerTextCut
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

private const val SETTLE = "Couldn't check whether your last save went through. Tap Save to check again."

@OptIn(ExperimentalCoroutinesApi::class)
class EntryEditorViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private lateinit var trackers: TrackerRepository
    private lateinit var vm: EntryEditorViewModel
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val clock = FixedAppClock(now)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        people = PeopleRepository(db, journal, clock)
        trackers = TrackerRepository(db)
        vm =
            vms.track(
                EntryEditorViewModel(journal, people, clock, InMemoryPhotoStore(), SavedStateHandle(), SaveMoments(journal, InMemoryReminderSettings(), clock)),
            )
        vm.state.onEach { }.launchIn(scope)
    }

    @AfterTest fun tearDown() {
        // Stops every ViewModel the test made, so none outlives it and leaks into a later test.
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    @Test fun loadsPeopleNamesAndToday() {
        await { people.create("Sam", "sam") }
        vm.load(null, null, null)
        val s = until { it.people.isNotEmpty() && it.names.isNotEmpty() }
        assertEquals(listOf("sam"), s.people.map { it.handle })
        assertEquals(mapOf("sam" to "Sam"), s.names)
        assertEquals(LocalDate(2026, 12, 4), s.today)
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun until(pred: (EntryEditorUiState) -> Boolean) = await { vm.state.first(pred) }

    // The form is mirrored into the saved state by its own coroutine, which can still be running on a
    // database thread when a state the test waited for arrives: wait for the mirror, never read it once.
    private fun awaitSaved(handle: SavedStateHandle, key: String, ready: (String?) -> Boolean): String? =
        await {
            while (!ready(handle.get<String>(key))) delay(5)
            handle.get<String>(key)
        }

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
        val s = until { it.peoplePrompt.pending.isNotEmpty() }
        assertEquals(setOf("jo"), s.peoplePrompt.pending)
        assertFalse(s.saved)
        val stored = await { journal.timeline().first().single() }
        assertEquals("met @jo", stored.text)
        assertTrue(stored.mentioned.isEmpty())

        vm.addPerson("jo", "Jo")
        until { it.saved }
        val after = await { journal.item(stored.id).first() }
        assertEquals(listOf("Jo"), after!!.mentioned.map { it.displayName })
        // No race: resolve() clears the handle and sets saved in one update.
        assertTrue(vm.state.value.peoplePrompt.pending.isEmpty())
    }

    @Test fun dismissWithoutPendingPeopleDoesNothing() {
        vm.load(null)
        until { it.loaded }

        vm.dismissPending()

        assertFalse(vm.state.value.saved)
    }

    @Test fun duplicateHandleShowsErrorAndKeepsPrompt() {
        await { people.create("Other", "jo") }
        // "jo" is now known, so use a handle that is unknown then made known behind our back.
        vm.load(null)
        until { it.loaded }
        vm.setText("met @kim")
        vm.save()
        until { it.peoplePrompt.pending.isNotEmpty() }
        await { people.create("Kim", "kim") }
        vm.addPerson("kim", "Kim again")
        val s = until { it.peoplePrompt.errors.isNotEmpty() }
        assertEquals(setOf("kim"), s.peoplePrompt.pending)
        assertEquals("Handle @kim is already taken", s.peoplePrompt.errors.getValue("kim").english())
        assertFalse(s.saved)
    }

    /** #110 review: a refused name still reads as the refusal, not "Please try again". */
    @Test fun blankNameShowsItsRefusal() {
        vm.load(null)
        until { it.loaded }
        vm.setText("met @kim")
        vm.save()
        until { it.peoplePrompt.pending.isNotEmpty() }
        vm.addPerson("kim", "  ")
        val s = until { it.peoplePrompt.errors.isNotEmpty() }
        assertEquals("Name is blank", s.peoplePrompt.errors.getValue("kim").english())
    }

    /** A refusal that comes back wrapped still reads as the refusal. */
    @Test fun aWrappedRefusalShowsItsSentence() {
        vm.createPerson = { _, _ ->
            DataResult.Error(AppError.DatabaseError.QueryError(AppError.ValidationError.Refused(InputProblem.NAME_BLANK)))
        }
        vm.load(null)
        until { it.loaded }
        vm.setText("met @kim")
        vm.save()
        until { it.peoplePrompt.pending.isNotEmpty() }
        vm.addPerson("kim", "Kim")
        assertEquals("Name is blank", until { it.peoplePrompt.errors.isNotEmpty() }.peoplePrompt.errors.getValue("kim").english())
    }

    private fun openWith(text: String, handles: Int) {
        vm.load(null)
        until { it.loaded }
        vm.setText(text)
        vm.save()
        until { it.peoplePrompt.pending.size == handles }
    }

    @Test fun addPersonDoubleTapCreatesOnce() {
        openWith("met @jo", 1)
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        vm.createPerson = { name, handle ->
            calls++
            gate.await()
            people.create(name, handle)
        }
        vm.addPerson("jo", "Jo")
        vm.addPerson("jo", "Jo")
        assertEquals(setOf("jo"), vm.state.value.peoplePrompt.adding)
        gate.complete(Unit)
        until { it.saved }
        assertEquals(1, calls)
        assertEquals(1, await { people.people().first().size })
        // No race: resolve() clears the errors and sets saved in one update.
        assertTrue(vm.state.value.peoplePrompt.errors.isEmpty())
    }

    @Test fun errorIsPerHandle() {
        vm.load(null)
        until { it.loaded }
        vm.setText("met @kim and @lee")
        vm.save()
        until { it.peoplePrompt.pending.size == 2 }
        await { people.create("Kim", "kim") }
        vm.addPerson("kim", "Kim again")
        val s = until { it.peoplePrompt.errors.isNotEmpty() }
        assertEquals(setOf("kim"), s.peoplePrompt.errors.keys)
        assertTrue(s.peoplePrompt.adding.isEmpty())
        assertEquals(setOf("kim", "lee"), s.peoplePrompt.pending)
        // A retry clears the handle's own error; the other handle was never touched.
        vm.addPerson("lee", "Lee")
        val after = until { "lee" !in it.peoplePrompt.pending }
        assertEquals(setOf("kim"), after.peoplePrompt.errors.keys)
    }

    @Test fun dismissIgnoredWhileAddInFlight() {
        openWith("met @jo and @al", 2)
        val gate = CompletableDeferred<Unit>()
        vm.createPerson = { name, handle ->
            gate.await()
            people.create(name, handle)
        }
        vm.addPerson("jo", "Jo")
        assertEquals(setOf("jo"), vm.state.value.peoplePrompt.adding)
        vm.dismissPending()
        vm.skipPerson("jo")
        assertEquals(setOf("jo", "al"), vm.state.value.peoplePrompt.pending)
        assertFalse(vm.state.value.saved)
        gate.complete(Unit)
        val s = until { "jo" !in it.peoplePrompt.pending }
        assertEquals(setOf("al"), s.peoplePrompt.pending)
        assertTrue(s.peoplePrompt.adding.isEmpty())
        vm.dismissPending()
        until { it.saved }
    }

    @Test fun addPersonExceptionClearsInFlight() {
        openWith("met @jo", 1)
        vm.createPerson = { _, _ -> throw IllegalStateException("boom") }
        vm.addPerson("jo", "Jo")
        val s = until { it.peoplePrompt.errors.isNotEmpty() }
        assertTrue(s.peoplePrompt.adding.isEmpty())
        assertEquals(setOf("jo"), s.peoplePrompt.pending)
        vm.dismissPending()
        until { it.saved }
    }

    @Test fun notNowFinishesWithoutCreating() {
        vm.load(null)
        until { it.loaded }
        vm.setText("met @jo")
        vm.save()
        until { it.peoplePrompt.pending.isNotEmpty() }
        vm.skipPerson("jo")
        until { it.saved }
        assertEquals(0, await { people.people().first().size })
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
        val id = (await { journal.saveEntry(null, EntryDraft(text = "bye", mood = null, occurredAt = now)) } as DataResult.Success).data
        vm.load(id)
        until { it.loaded }
        vm.delete()
        until { it.deleted }
        assertTrue(await { journal.timeline().first() }.isEmpty())
    }

    @Test fun freshEditorIsNotDirty() {
        assertFalse(vm.state.value.isDirty)
        vm.load(null)
        until { it.loaded }
        assertFalse(vm.state.value.isDirty)
    }

    @Test fun typingMakesDirty() {
        vm.load(null)
        until { it.loaded }
        vm.setText("a")
        assertTrue(vm.state.value.isDirty)
        vm.setText("")
        assertFalse(vm.state.value.isDirty)
        vm.setMood(Mood(0.5, 0.0))
        assertTrue(vm.state.value.isDirty)
        vm.clearMood()
        vm.setOccurredAt(Instant.parse("2026-12-01T10:00:00Z"))
        assertTrue(vm.state.value.isDirty)
    }

    @Test fun editingTheTextMakesDirtyAndRevertingClears() {
        val id = (await { journal.saveEntry(null, EntryDraft("original", Mood(0.5, null), now)) } as DataResult.Success).data
        vm.load(id)
        until { it.loaded }
        assertFalse(vm.state.value.isDirty)
        vm.setText("original, edited")
        assertTrue(vm.state.value.isDirty)
        vm.setText("original")
        assertFalse(vm.state.value.isDirty)
    }

    @Test fun savedEditorIsNotDirty() {
        vm.load(null)
        until { it.loaded }
        vm.setText("kept")
        assertTrue(vm.state.value.isDirty)
        vm.save()
        val s = until { it.saved }
        assertFalse(s.isDirty)
    }

    @Test fun saveReportsTheIdAndWhetherItWasNew() {
        vm.load(null)
        until { it.loaded }
        vm.setText("first")
        vm.save()
        val s = until { it.saved }
        val id = await { journal.timeline().first().single() }.id
        assertEquals(id, s.savedId)
        assertTrue(s.isNew)

        val edit = vms.track(
            EntryEditorViewModel(
                journal,
                people,
                FixedAppClock(now),
                InMemoryPhotoStore(),
                SavedStateHandle(),
                SaveMoments(journal, InMemoryReminderSettings(), FixedAppClock(now)),
            ),
        )
        edit.load(id)
        await { edit.state.first { it.loaded } }
        edit.setText("second")
        edit.save()
        val e = await { edit.state.first { it.saved } }
        assertEquals(id, e.savedId)
        assertFalse(e.isNew)
    }

    private fun editor(handle: SavedStateHandle) =
        vms.track(
            EntryEditorViewModel(
                journal,
                people,
                FixedAppClock(now),
                InMemoryPhotoStore(),
                handle,
                SaveMoments(journal, InMemoryReminderSettings(), FixedAppClock(now)),
            ),
        )

    private fun EntryEditorViewModel.loaded(): EntryEditorUiState = await { state.first { it.loaded } }

    @Test fun newEntryDraftComesBackAfterRecreation() {
        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(null)
        first.loaded()
        first.setText("half written")
        first.setMood(Mood(0.5, -1.0))
        awaitSaved(handle, "editor_draft") { it?.contains("half written") == true && it.contains("0.5") }

        val second = editor(handle)
        second.load(null)
        val s = second.loaded()
        assertEquals("half written", s.text)
        assertEquals(Mood(0.5, -1.0), s.mood)
        assertTrue(s.isDirty)
    }

    @Test fun aNewEntryStartsFromHandedText() {
        val e = editor(SavedStateHandle())
        e.load(null, "Walked @sam", Face.GOOD)
        val s = e.loaded()
        assertEquals("Walked @sam", s.text)
        assertEquals(Mood(Face.GOOD.valence, null), s.mood)
        assertTrue(s.isDirty)
    }

    /** The longest text the composer keeps, handed over: its draft is kept, so a kill in the editor loses nothing. */
    @Test fun aHandOffAtTheComposersCapComesBackAfterAKill() {
        val text = "a".repeat(DRAFT_TEXT_CAP).let { it.take(composerTextCut(it)) }
        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(null, text, Face.AWFUL)
        first.loaded()
        awaitSaved(handle, EDITOR_DRAFT_KEY) { it != null }

        val second = editor(handle)
        second.load(null, text, Face.AWFUL)
        assertEquals(text, second.loaded().text)
    }

    @Test fun aRestoredDraftWinsOverHandedText() {
        val handle = SavedStateHandle()
        handle[EDITOR_DRAFT_KEY] = EditorDraft.of("kept", null, now).encode()
        val e = editor(handle)
        e.load(null, "handed", Face.GREAT)
        val s = e.loaded()
        assertEquals("kept", s.text)
        assertNull(s.mood)
    }

    @Test fun handedTextIsIgnoredForAnExistingEntry() {
        vm.load(null)
        until { it.loaded }
        vm.setText("stored text")
        vm.save()
        until { it.saved }
        val id = await { journal.timeline().first().single() }.id
        val e = editor(SavedStateHandle())
        e.load(id, "handed", Face.BAD)
        assertEquals("stored text", await { e.state.first { it.loaded && it.text.isNotEmpty() } }.text)
    }

    @Test fun theHandedSeedIsRememberedAsTaken() {
        val handle = SavedStateHandle()
        val e = editor(handle)
        e.load(null, "tea", Face.GOOD)
        e.loaded()
        assertEquals(true, handle.get<Boolean>("editor_seeded"))
    }

    /** The owner cleared the handed text: after a kill the route still carries it, but it is not applied again. */
    @Test fun aConsumedSeedIsNotAppliedAgain() {
        val e = editor(SavedStateHandle(mapOf("editor_seeded" to true)))
        e.load(null, "tea", Face.GOOD)
        val s = e.loaded()
        assertEquals("", s.text)
        assertNull(s.mood)
    }

    @Test fun existingEntryDraftWinsOverTheDatabase() {
        vm.load(null)
        until { it.loaded }
        vm.setText("saved text")
        vm.save()
        until { it.saved }
        val id = await { journal.timeline().first().single() }.id

        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(id)
        first.loaded()
        first.setText("edited")
        awaitSaved(handle, "editor_draft") { it?.contains("edited") == true }

        val second = editor(handle)
        second.load(id)
        val s = second.loaded()
        assertEquals("edited", s.text)
        assertTrue(s.isDirty)
        assertEquals("saved text", s.baseline?.text)
    }

    @Test fun cleanEditorSavesNoDraft() {
        vm.load(null)
        until { it.loaded }
        vm.setText("saved text")
        vm.save()
        until { it.saved }
        val id = await { journal.timeline().first().single() }.id

        val handle = SavedStateHandle()
        val edit = editor(handle)
        edit.load(id)
        edit.loaded()
        assertEquals(null, handle.get<String>("editor_draft"))
    }

    @Test fun savingClearsTheDraft() {
        val handle = SavedStateHandle()
        val edit = editor(handle)
        edit.load(null)
        edit.loaded()
        edit.setText("about to save")
        assertNotNull(handle.get<String>("editor_draft"))
        edit.save()
        await { edit.state.first { it.saved } }
        assertEquals(null, awaitSaved(handle, "editor_draft") { it == null })
    }

    @Test fun overCapTextIsNotSaved() {
        val handle = SavedStateHandle()
        val edit = editor(handle)
        edit.load(null)
        edit.loaded()
        edit.setText("x".repeat(100_001))
        assertEquals(null, handle.get<String>("editor_draft"))
    }

    @Test fun escapedTextOverTheCapIsNotSaved() {
        // 60,000 newlines are under the character cap but encode to over 120,000 characters.
        val handle = SavedStateHandle()
        val edit = editor(handle)
        edit.load(null)
        edit.loaded()
        edit.setText("\n".repeat(60_000))
        assertEquals(null, handle.get<String>("editor_draft"))
    }

    @Test fun goingOverTheCapKeepsTheLastDraftThatFit() {
        val handle = SavedStateHandle()
        val edit = editor(handle)
        edit.load(null)
        edit.loaded()
        edit.setText("fits")
        edit.setText("x".repeat(100_001))
        val second = editor(handle)
        second.load(null)
        assertEquals("fits", second.loaded().text)
    }

    @Test fun aRestoredDraftWhoseSaveWentThroughCloses() {
        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(null)
        first.loaded()
        first.setText("before home")
        val kept = awaitSaved(handle, "editor_draft") { it?.contains("before home") == true }!!
        first.save()
        await { first.state.first { it.saved } }
        // What Android kept at onStop, while the save was still running: the draft and the save marker.
        val stale = SavedStateHandle(mapOf("editor_draft" to kept, "editor_saving" to handle.get<String>("editor_saving")!!))
        val second = editor(stale)
        second.load(null)
        assertTrue(await { second.state.first { it.saved } }.saved)
        assertNull(awaitSaved(stale, "editor_draft") { it == null })
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    @Test fun aRestoredDraftWhoseSaveNeverLandedStays() {
        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(null)
        first.loaded()
        first.setText("before home")
        val kept = awaitSaved(handle, "editor_draft") { it?.contains("before home") == true }!!
        val marker = SaveMarker(now.toEpochMilliseconds(), "before home".hashCode(), null, now.toEpochMilliseconds())
        val stale = SavedStateHandle(mapOf("editor_draft" to kept, "editor_saving" to marker.encode()))
        val second = editor(stale)
        second.load(null)
        val s = await { second.state.first { it.loaded && !it.saving } }
        assertEquals("before home", s.text)
        assertFalse(s.saved)
        // No race: the check removes the marker before the update that clears saving.
        assertNull(stale.get<String>("editor_saving"))
        second.setText("edited")
        assertEquals("edited", second.state.value.text)
    }

    @Test fun aRestoredOverCapDraftWhoseSaveWentThroughCloses() {
        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(null)
        first.loaded()
        first.setText("fits")
        // Too long to keep: the draft keeps "fits", the marker what was saved.
        first.setText("x".repeat(100_001))
        val kept = awaitSaved(handle, "editor_draft") { it?.contains("fits") == true }!!
        first.save()
        await { first.state.first { it.saved } }
        val stale = SavedStateHandle(mapOf("editor_draft" to kept, "editor_saving" to handle.get<String>("editor_saving")!!))
        val second = editor(stale)
        second.load(null)
        assertTrue(await { second.state.first { it.saved } }.saved)
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    @Test fun aRestoredMarkerWithoutADraftStillFindsTheSave() {
        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(null)
        first.loaded()
        first.setText("saved then killed")
        first.save()
        await { first.state.first { it.saved } }
        // The draft went with the save; only the marker was kept.
        val stale = SavedStateHandle(mapOf("editor_saving" to handle.get<String>("editor_saving")!!))
        val second = editor(stale)
        second.load(null)
        assertTrue(await { second.state.first { it.saved } }.saved)
        assertEquals(1, await { journal.timeline().first() }.size)
    }

    @Test fun anEditDuringASaveIsIgnored() {
        val edit = editor(SavedStateHandle())
        edit.load(null)
        edit.loaded()
        edit.setText("first words")
        val gate = CompletableDeferred<Unit>()
        val held = CompletableDeferred<Unit>()
        // Hold the writer so the save waits mid-way.
        val holder = CoroutineScope(Dispatchers.IO).launch {
            db.useWriterConnection {
                held.complete(Unit)
                gate.await()
            }
        }
        try {
            await { held.await() }
            edit.save()
            assertTrue(edit.state.value.saving)
            edit.setText("typed while saving")
            assertEquals("first words", edit.state.value.text)
        } finally {
            gate.complete(Unit)
            await { holder.join() }
        }
        assertTrue(await { edit.state.first { it.saved } }.saved)
    }

    /** Deleting while a save runs would drop what is being saved, or fail the save (the check-in refuses it too). */
    @Test fun deleteWaitsForTheSave() {
        val id = (await { journal.saveEntry(null, EntryDraft(text = "first words", mood = null, occurredAt = now)) } as DataResult.Success).data
        val handle = SavedStateHandle()
        val edit = editor(handle)
        edit.load(id)
        edit.loaded()
        edit.setText("better words")
        val gate = CompletableDeferred<Unit>()
        val held = CompletableDeferred<Unit>()
        // Hold the writer so the save waits mid-way.
        val holder = CoroutineScope(Dispatchers.IO).launch {
            db.useWriterConnection {
                held.complete(Unit)
                gate.await()
            }
        }
        try {
            await { held.await() }
            edit.save()
            assertNull(handle.get<String>("editor_saving"), "an edit keeps no marker")
            edit.delete()
        } finally {
            gate.complete(Unit)
            await { holder.join() }
        }
        assertFalse(await { edit.state.first { it.saved || it.deleted } }.deleted)
        assertEquals("better words", await { journal.item(id).first() }?.text)
    }

    @Test fun theMarkerOutlastsTheNewPeoplePrompt() {
        val handle = SavedStateHandle()
        val first = editor(handle)
        first.load(null)
        first.loaded()
        first.setText("lunch with @nobody")
        first.save()
        await { first.state.first { it.peoplePrompt.pending.isNotEmpty() } }
        // Still unsaved as far as closing goes: a kill now must not lead to a second entry.
        assertNotNull(SaveMarker.decode(handle.get<String>("editor_saving")))
    }

    @Test fun aFailedLookupKeepsTheDraftLockedAndTheMarker() {
        // A database whose entries table is gone: every lookup fails.
        val broken = inMemoryLatticeDatabase()
        await { broken.useWriterConnection { c -> c.execSQL("ALTER TABLE entries RENAME TO entries_gone") } }
        val brokenJournal = JournalRepository(broken, FixedAppClock(now), InMemoryPhotoStore())
        // Blank text: Save would be off for it, but the check can still be retried.
        val draft = EditorDraft.of("   ", null, now).encode()
        val marker = SaveMarker(now.toEpochMilliseconds(), "before home".hashCode(), null, now.toEpochMilliseconds()).encode()
        val stale = SavedStateHandle(mapOf("editor_draft" to draft, "editor_saving" to marker))
        val second = vms.track(
            EntryEditorViewModel(
                brokenJournal,
                people,
                FixedAppClock(now),
                InMemoryPhotoStore(),
                stale,
                SaveMoments(brokenJournal, InMemoryReminderSettings(), FixedAppClock(now)),
            ),
        )
        second.load(null)
        val s = await { second.state.first { it.error != null } }
        assertEquals(SETTLE, s.error.english())
        assertTrue(s.settling)
        assertFalse(s.saved)
        // Locked: an edit is ignored, and the marker stays for the next check.
        assertTrue(s.canSave)
        second.setText("changed")
        assertEquals("   ", second.state.value.text)
        // Save checks again rather than saving: it fails the same way, and nothing changes.
        second.save()
        assertEquals(SETTLE, await { second.state.first { it.error != null && !it.saving } }.error.english())
        assertEquals(marker, stale.get<String>("editor_saving"))
        vms.clear(scope)
        broken.close()
    }

    /** A new entry brings its save moment (#125); with no mood it has no face. */
    @Test fun aNewEntryShowsTheMoment() {
        vm.load(null)
        until { it.loaded }
        vm.setText("a quiet day")
        vm.save()
        val m = assertNotNull(until { it.saved }.moment)
        assertNull(m.face)
        assertEquals(MomentLine.ThisWeek(EntryKind.ENTRY, 1), m.line)
    }

    /** Editing an old entry is not logging: it saves and closes as before, with no moment. */
    @Test fun anEditShowsNoMoment() {
        val id = await { (journal.saveEntry(null, EntryDraft("first", null, now)) as DataResult.Success).data }
        vm.load(id)
        until { it.loaded && !it.isNew }
        vm.setText("first, edited")
        vm.save()
        assertNull(until { it.saved }.moment)
    }

    /** A backdated new entry is logged for its own day and time (#125). */
    @Test fun aBackdatedEntryNamesItsOwnTime() {
        vm.load(null)
        until { it.loaded }
        vm.setText("about last week")
        vm.setOccurredAt(Instant.parse("2026-11-27T08:00:00Z"))
        vm.save()
        assertEquals(LocalDateTime(2026, 11, 27, 8, 0), assertNotNull(until { it.saved }.moment).at)
    }

    /** With the new-people prompt, the moment waits until the prompt is answered and the entry is saved. */
    @Test fun theMomentWaitsForTheNewPeoplePrompt() {
        vm.load(null)
        until { it.loaded }
        vm.setText("met @jo")
        vm.save()
        val prompted = until { it.peoplePrompt.pending.isNotEmpty() }
        assertFalse(prompted.saved)
        vm.skipPerson("jo")
        val s = until { it.saved }
        assertNotNull(s.moment)
    }
}
