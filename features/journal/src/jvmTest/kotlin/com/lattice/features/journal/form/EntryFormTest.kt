package com.lattice.features.journal.form

import androidx.lifecycle.SavedStateHandle
import androidx.room.useReaderConnection
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.journal.TestViewModels
import com.lattice.features.journal.moment.SaveMoments
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout

/** What the entry form's view model tests share: a journal in memory at noon on 4 December 2026, and forms opened on it. */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class EntryFormTest {
    protected val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
    protected lateinit var db: LatticeDatabase
    protected lateinit var journal: JournalRepository
    protected lateinit var people: PeopleRepository
    protected lateinit var trackers: TrackerRepository
    protected lateinit var store: InMemoryPhotoStore
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    /** Every view model a test builds; stopped and awaited before the database closes and Main is reset. */
    private val vms = TestViewModels()

    @BeforeTest fun openJournal() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        store = InMemoryPhotoStore()
        journal = JournalRepository(db, clock, store)
        people = PeopleRepository(db, journal, clock)
        trackers = TrackerRepository(db)
    }

    @AfterTest fun closeJournal() {
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    protected fun form(
        start: FormStart = FormStart(),
        handle: SavedStateHandle = SavedStateHandle(),
        photos: PhotoStore = store,
        clock: AppClock = this.clock,
    ): EntryFormViewModel {
        // Saved by the form's own clock, as in the app.
        val journal = JournalRepository(db, clock, store)
        val moments = SaveMoments(journal, InMemoryReminderSettings(), clock)
        val vm = vms.track(EntryFormViewModel(start, journal, trackers, people, photos, handle, clock, moments))
        // Keep the WhileSubscribed state flow hot.
        vm.state.onEach { }.launchIn(scope)
        return vm
    }

    protected fun writing(handle: SavedStateHandle = SavedStateHandle()) = form(FormStart(writing = true), handle)

    protected fun edit(id: Long, handle: SavedStateHandle = SavedStateHandle(), photos: PhotoStore = store) =
        form(FormStart(entryId = id, writing = true), handle, photos)

    protected fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    protected fun <T> ok(r: DataResult<T>): T = (r as DataResult.Success).data

    /** The state flow is combined off-thread, so wait for it to reflect the last action. */
    protected fun EntryFormViewModel.until(pred: (EntryFormUiState) -> Boolean): EntryFormUiState = await { state.first(pred) }

    /** Read, with the board in. */
    protected fun EntryFormViewModel.ready(): EntryFormUiState = until { it.editable && it.board.isNotEmpty() }

    /** Saves and waits for the end of it, whichever it is. */
    protected fun EntryFormViewModel.saveAndWait(): EntryFormUiState {
        until { it.canSave }
        save()
        return until { it.saved || it.error != null || it.peoplePrompt.pending.isNotEmpty() }
    }

    // The form is mirrored into the saved state by its own coroutine, which can still be running on a
    // database thread when a state the test waited for arrives: wait for the mirror, never read it once.
    protected fun SavedStateHandle.awaitDraft(ready: (String?) -> Boolean): String? = await {
        while (!ready(get<String>(FORM_DRAFT_KEY))) delay(5)
        get<String>(FORM_DRAFT_KEY)
    }

    protected fun saved(draft: EntryDraft): Long = await { ok(journal.saveEntry(null, draft)) }

    protected fun person(name: String): Long = await { ok(people.create(name, name.lowercase())) }

    protected fun trackerId(tag: String): Long = await { trackers.all().first().single { it.tag == tag }.id }

    protected fun entries() = await { journal.timeline().first() }

    /** What the row's leftover `kind` says (#180). */
    protected fun kindOf(id: Long): String = await {
        db.useReaderConnection { c ->
            c.usePrepared("SELECT kind FROM entries WHERE id = $id") { s ->
                s.step()
                s.getText(0)
            }
        }
    }

    protected fun item(id: Long) = await { journal.item(id).first()!! }

    protected fun source(vararg b: Byte): suspend () -> ByteArray = { b }

    protected fun stored(b: Byte): PhotoRef {
        val p = await { ok(store.add(byteArrayOf(b))) }
        return PhotoRef(p.fileName, p.width, p.height)
    }

    /** [inner], except that file checks wait for [gate]: a restore stays in flight until it opens. */
    protected class GatedExists(private val inner: PhotoStore, val gate: CompletableDeferred<Unit> = CompletableDeferred()) : PhotoStore by inner {
        override suspend fun exists(fileName: String): Boolean {
            gate.await()
            return inner.exists(fileName)
        }
    }
}
