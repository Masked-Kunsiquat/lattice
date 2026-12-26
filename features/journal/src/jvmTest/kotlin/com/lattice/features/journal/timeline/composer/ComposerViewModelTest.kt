package com.lattice.features.journal.timeline.composer

import androidx.lifecycle.SavedStateHandle
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.MomentLine
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.TestViewModels
import com.lattice.features.journal.english
import com.lattice.features.journal.entry.DRAFT_TEXT_CAP
import com.lattice.features.journal.moment.SaveMoments
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_could_not_save
import com.lattice.features.journal.saving.SETTLE_ERROR
import com.lattice.features.journal.saving.SaveMarker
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout

/** The composer's state: saving in place, its draft and save marker, the unknown-handle prompts (#129). */
class ComposerViewModelTest {
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var people: PeopleRepository
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private val clock = FixedAppClock(now)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        people = PeopleRepository(db, journal, clock)
    }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun composer(
        handle: SavedStateHandle = SavedStateHandle(),
        j: JournalRepository = journal,
    ): ComposerViewModel {
        val c = vms.track(ComposerViewModel(j, people, clock, handle, SaveMoments(j, InMemoryReminderSettings(), clock)))
        c.state.onEach { }.launchIn(scope)
        return c
    }

    private fun ComposerViewModel.until(pred: (ComposerUiState) -> Boolean) = await { state.first(pred) }

    private fun entries() = await { journal.timeline().first() }

    private fun awaitSaved(handle: SavedStateHandle, key: String, ready: (String?) -> Boolean): String? =
        await {
            while (!ready(handle.get<String>(key))) delay(5)
            handle.get<String>(key)
        }

    @Test fun sendSavesAnEntryNow() {
        val c = composer()
        c.setText("  Tea with @sam  ")
        c.tapFace(Face.GOOD)
        await { people.create("Sam Ito", "sam") }
        c.send(c.state.value.text)
        c.until { it.newestSaved != null }
        val e = entries().single()
        assertEquals(EntryKind.ENTRY, e.kind)
        assertEquals("Tea with @sam", e.text)
        assertEquals(Face.GOOD.valence, e.mood?.valence)
        assertEquals(now, e.occurredAt)
        assertEquals(listOf("Sam Ito"), e.mentioned.map { it.displayName })
        assertTrue(e.withPeople.isEmpty())
    }

    @Test fun aFaceTapWithABlankBoxOpensTheCheckIn() {
        val c = composer()
        assertFalse(c.tapFace(Face.BAD))
        assertNull(c.state.value.face)
    }

    @Test fun tappingTheFaceAgainClearsIt() {
        val c = composer()
        c.setText("x")
        assertTrue(c.tapFace(Face.GOOD))
        assertEquals(Face.GOOD, c.state.value.face)
        c.tapFace(Face.GOOD)
        assertNull(c.state.value.face)
    }

    @Test fun clearingTheTextClearsTheFace() {
        val c = composer()
        c.setText("x")
        c.tapFace(Face.GOOD)
        c.setText("")
        assertNull(c.state.value.face)
        assertFalse(c.state.value.canSend)
    }

    @Test fun blankTextCannotBeSent() {
        val c = composer()
        c.setText("   ")
        assertFalse(c.state.value.canSend)
        c.send(c.state.value.text)
        assertTrue(entries().isEmpty())
        assertFalse(c.state.value.saving)
    }

    /** Holds the database's writer so a save waits mid-way; [block] runs while it waits. */
    private fun whileTheSaveWaits(block: () -> Unit) {
        val gate = CompletableDeferred<Unit>()
        val held = CompletableDeferred<Unit>()
        val holder = CoroutineScope(Dispatchers.IO).launch {
            db.useWriterConnection {
                held.complete(Unit)
                gate.await()
            }
        }
        try {
            await { held.await() }
            block()
        } finally {
            gate.complete(Unit)
            await { holder.join() }
        }
    }

    @Test fun aSecondSendDuringASaveIsIgnored() {
        val c = composer()
        c.setText("once")
        whileTheSaveWaits {
            c.send(c.state.value.text)
            assertTrue(c.state.value.saving)
            c.send(c.state.value.text)
        }
        c.until { it.newestSaved != null }
        assertEquals(1, entries().size)
    }

    @Test fun editsAreIgnoredWhileSaving() {
        val c = composer()
        c.setText("first words")
        c.tapFace(Face.GOOD)
        whileTheSaveWaits {
            c.send(c.state.value.text)
            c.setText("more")
            c.tapFace(Face.GREAT)
            assertEquals("first words", c.state.value.text)
            assertEquals(Face.GOOD, c.state.value.face)
        }
        c.until { it.newestSaved != null }
    }

    @Test fun afterASaveTheBoxClearsAndTheMomentIsBuilt() {
        val handle = SavedStateHandle()
        val c = composer(handle)
        c.setText("a quiet day")
        c.tapFace(Face.MEH)
        val before = c.state.value.generation
        c.send(c.state.value.text)
        val s = c.until { it.moment != null }
        assertEquals("", s.text)
        assertNull(s.face)
        assertTrue(s.generation > before)
        assertEquals(entries().single().id, s.newestSaved)
        assertEquals(Face.MEH, s.moment!!.face)
        assertEquals(MomentLine.ThisWeek(EntryKind.ENTRY, 1), s.moment!!.line)
        awaitSaved(handle, COMPOSER_DRAFT_KEY) { it == null }
        assertNull(handle.get<String>(COMPOSER_SAVING_KEY))
        c.momentShown(s.moment!!)
        assertNull(c.state.value.moment)
    }

    @Test fun theDraftSurvivesAKill() {
        val handle = SavedStateHandle()
        val first = composer(handle)
        first.setText("half")
        first.tapFace(Face.MEH)
        awaitSaved(handle, COMPOSER_DRAFT_KEY) { it?.contains("half") == true && it.contains("MEH") }
        val second = composer(handle)
        assertEquals("half", second.state.value.text)
        assertEquals(Face.MEH, second.state.value.face)
    }

    @Test fun aDraftOverTheCapIsNotKept() {
        val handle = SavedStateHandle()
        val c = composer(handle)
        c.setText("fits")
        c.setText("x".repeat(DRAFT_TEXT_CAP + 1))
        val kept = handle.get<String>(COMPOSER_DRAFT_KEY)
        assertTrue(kept != null && "fits" in kept)
        assertEquals("fits", composer(handle).state.value.text)
    }

    @Test fun aFailedSaveKeepsTheTextAndSaysSo() {
        val broken = inMemoryLatticeDatabase()
        await { broken.useWriterConnection { c -> c.execSQL("ALTER TABLE entries RENAME TO entries_gone") } }
        val brokenJournal = JournalRepository(broken, clock, InMemoryPhotoStore())
        val handle = SavedStateHandle()
        val c = composer(handle, brokenJournal)
        c.setText("keep me")
        c.tapFace(Face.GOOD)
        c.send(c.state.value.text)
        val s = c.until { it.error != null && !it.saving }
        assertEquals(uiText(Res.string.message_could_not_save).english(), s.error.english())
        assertEquals("keep me", s.text)
        assertEquals(Face.GOOD, s.face)
        assertFalse(s.locked)
        assertNull(handle.get<String>(COMPOSER_SAVING_KEY))
        vms.clear(scope)
        broken.close()
    }

    @Test fun anUnknownHandleAsksBeforeClearing() {
        val c = composer()
        c.setText("with @newbie")
        c.send(c.state.value.text)
        val s = c.until { it.peoplePrompt.pending.isNotEmpty() }
        assertEquals(setOf("newbie"), s.peoplePrompt.pending)
        assertEquals("with @newbie", s.text)
        assertTrue(s.locked)
        assertNull(s.moment)
        c.addPerson("newbie", "Newbie")
        val done = c.until { it.moment != null }
        assertEquals("", done.text)
        assertTrue(done.peoplePrompt.pending.isEmpty())
        assertEquals(listOf("Newbie"), entries().single().mentioned.map { it.displayName })
    }

    @Test fun dismissingThePromptsClears() {
        val c = composer()
        c.setText("with @newbie")
        c.send(c.state.value.text)
        c.until { it.peoplePrompt.pending.isNotEmpty() }
        c.dismissPending()
        val s = c.until { it.moment != null }
        assertEquals("", s.text)
        assertEquals(1, entries().size)
        assertTrue(await { people.people().first() }.isEmpty())
    }

    /** What a killed process leaves: the draft, and the marker of a save that may have landed. */
    private fun keptState(text: String, landed: Boolean): SavedStateHandle {
        if (landed) await { journal.saveEntry(null, EntryDraft(text, null, now)) }
        val marker = SaveMarker(now.toEpochMilliseconds(), text.hashCode(), null, now.toEpochMilliseconds()).encode()
        return SavedStateHandle(mapOf(COMPOSER_DRAFT_KEY to ComposerDraft(text, null).encode(), COMPOSER_SAVING_KEY to marker))
    }

    @Test fun aRestoredSaveThatLandedClears() {
        val handle = keptState("tea with sam", landed = true)
        val c = composer(handle)
        val s = c.until { !it.settling && !it.saving }
        assertEquals("", s.text)
        assertEquals(1, entries().size)
        assertNull(handle.get<String>(COMPOSER_SAVING_KEY))
        awaitSaved(handle, COMPOSER_DRAFT_KEY) { it == null }
    }

    @Test fun aRestoredSaveThatLandedAsksAgain() {
        val c = composer(keptState("with @newbie", landed = true))
        val s = c.until { it.peoplePrompt.pending.isNotEmpty() }
        assertEquals(setOf("newbie"), s.peoplePrompt.pending)
        assertEquals("with @newbie", s.text)
        assertEquals(1, entries().size)
    }

    @Test fun aRestoredSaveThatNeverLandedKeepsTheText() {
        val handle = keptState("not saved", landed = false)
        val c = composer(handle)
        val s = c.until { !it.settling && !it.saving }
        assertEquals("not saved", s.text)
        assertFalse(s.locked)
        assertTrue(entries().isEmpty())
        assertNull(handle.get<String>(COMPOSER_SAVING_KEY))
    }

    @Test fun aFailedCheckStaysLockedAndSendChecksAgain() {
        val broken = inMemoryLatticeDatabase()
        await { broken.useWriterConnection { c -> c.execSQL("ALTER TABLE entries RENAME TO entries_gone") } }
        val brokenJournal = JournalRepository(broken, clock, InMemoryPhotoStore())
        val handle = keptState("before home", landed = false)
        val marker = handle.get<String>(COMPOSER_SAVING_KEY)
        val c = composer(handle, brokenJournal)
        val s = c.until { it.error != null }
        assertEquals(SETTLE_ERROR.english(), s.error.english())
        assertTrue(s.settling)
        assertTrue(s.canSend)
        assertTrue(s.locked)
        c.send(c.state.value.text)
        assertEquals(SETTLE_ERROR.english(), c.until { it.error != null && !it.saving }.error.english())
        assertEquals(marker, handle.get<String>(COMPOSER_SAVING_KEY))
        assertTrue(entries().isEmpty())
        vms.clear(scope)
        broken.close()
    }

    @Test fun handOffReturnsAndClears() {
        val handle = SavedStateHandle()
        val c = composer(handle)
        c.setText("long")
        c.tapFace(Face.GOOD)
        awaitSaved(handle, COMPOSER_DRAFT_KEY) { it?.contains("long") == true }
        val before = c.state.value.generation
        assertEquals("long" to Face.GOOD, c.handOff(c.state.value.text))
        assertEquals("", c.state.value.text)
        assertNull(c.state.value.face)
        assertTrue(c.state.value.generation > before)
        awaitSaved(handle, COMPOSER_DRAFT_KEY) { it == null }
        assertNotNull(c.state.value)
    }

    @Test fun handOffWhileLockedIsNullAndClearsNothing() {
        val c = composer()
        c.setText("keep")
        c.tapFace(Face.GOOD)
        whileTheSaveWaits {
            c.send(c.state.value.text)
            assertNull(c.handOff(c.state.value.text))
            assertEquals("keep", c.state.value.text)
            assertEquals(Face.GOOD, c.state.value.face)
        }
        c.until { it.newestSaved != null }
    }

    @Test fun sendUsesTheFieldsCurrentText() {
        val c = composer()
        c.setText("typed")
        c.send("typed later")
        c.until { it.newestSaved != null }
        assertEquals("typed later", entries().single().text)
    }

    @Test fun handOffUsesTheFieldsCurrentText() {
        val c = composer()
        c.setText("typed")
        c.tapFace(Face.GOOD)
        assertEquals("typed later" to Face.GOOD, c.handOff("typed later"))
        assertEquals("", c.state.value.text)
    }

    @Test fun aKeptDraftThatIsNotWhatWasSavedDoesNotAsk() {
        await { journal.saveEntry(null, EntryDraft("tea with sam", null, now)) }
        val marker = SaveMarker(now.toEpochMilliseconds(), "tea with sam".hashCode(), null, now.toEpochMilliseconds()).encode()
        val handle = SavedStateHandle(mapOf(COMPOSER_DRAFT_KEY to ComposerDraft("older words @newbie", null).encode(), COMPOSER_SAVING_KEY to marker))
        val c = composer(handle)
        val s = c.until { !it.settling && !it.saving }
        assertTrue(s.peoplePrompt.pending.isEmpty())
        assertEquals("", s.text)
        assertEquals(1, entries().size)
    }

    @Test fun aSecondDismissAfterFinishingDoesNothing() {
        val c = composer()
        c.setText("with @newbie")
        c.send(c.state.value.text)
        c.until { it.peoplePrompt.pending.isNotEmpty() }
        c.dismissPending()
        c.until { it.moment != null }
        c.setText("new words")
        c.dismissPending()
        val s = c.state.value
        assertEquals("new words", s.text)
        assertEquals(1, entries().size)
    }

    @Test fun aStaleMomentShownLeavesTheCurrentMoment() {
        val c = composer()
        c.setText("one")
        c.send(c.state.value.text)
        val a = c.until { it.moment != null }.moment!!
        c.setText("two")
        c.send(c.state.value.text)
        val b = c.until { it.moment != null && it.moment != a }.moment!!
        c.momentShown(a)
        assertEquals(b, c.state.value.moment)
        c.momentShown(b)
        assertNull(c.state.value.moment)
    }

    @Test fun theNewRowIsNamedAsSoonAsTheSaveLandsEvenWithPromptsPending() {
        val c = composer()
        c.setText("with @newbie")
        c.send(c.state.value.text)
        val s = c.until { it.peoplePrompt.pending.isNotEmpty() }
        assertEquals(entries().single().id, s.newestSaved)
        assertNull(s.moment)
    }

    @Test fun anEntranceShownWhilePromptsArePendingIsNotNamedAgainWhenTheyClose() {
        val c = composer()
        c.setText("with @newbie")
        c.send(c.state.value.text)
        val id = c.until { it.peoplePrompt.pending.isNotEmpty() }.newestSaved!!
        c.entranceShown(id)
        c.dismissPending()
        val s = c.until { it.moment != null }
        assertNull(s.newestSaved)
    }

    @Test fun entranceShownClearsTheRowOnceAndIgnoresAStaleId() {
        val c = composer()
        c.setText("hello")
        c.send(c.state.value.text)
        val id = c.until { it.moment != null }.newestSaved!!
        c.entranceShown(id + 1)
        assertEquals(id, c.state.value.newestSaved)
        c.entranceShown(id)
        assertNull(c.state.value.newestSaved)
        c.entranceShown(id)
        assertNull(c.state.value.newestSaved)
    }

    private class StepClock(var instant: Instant) : com.lattice.core.data.time.AppClock {
        override fun now(): Instant = instant
        override fun timeZone() = kotlinx.datetime.TimeZone.UTC
    }

    /** The reminder offer schedules from the moment's save time, so a prompt left open must not move it. */
    @Test fun theMomentKeepsTheSaveTimeThroughAnOpenPrompt() {
        val step = StepClock(now)
        val j = JournalRepository(db, step, InMemoryPhotoStore())
        val c = vms.track(ComposerViewModel(j, people, step, SavedStateHandle(), SaveMoments(j, InMemoryReminderSettings(), step)))
        c.state.onEach { }.launchIn(scope)
        c.setText("with @newbie")
        c.send(c.state.value.text)
        c.until { it.peoplePrompt.pending.isNotEmpty() }
        step.instant = now + kotlin.time.Duration.parse("1h")
        c.dismissPending()
        val m = c.until { it.moment != null }.moment!!
        assertEquals(kotlinx.datetime.LocalDateTime(2026, 12, 4, 12, 0), m.savedAt)
    }
}
