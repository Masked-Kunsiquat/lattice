package com.lattice.features.journal.saving

import androidx.lifecycle.SavedStateHandle
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone

private const val KEY = "form_saving"

/** An interrupted save is found, or known not to have landed, and never leads to a second entry. */
class SaveSettlerTest {
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private var time = now
    private val clock = object : AppClock {
        override fun now() = time
        override fun timeZone() = TimeZone.UTC
    }
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val steps = Channel<Settling>(Channel.UNLIMITED)
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository

    @BeforeTest fun setUp() {
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
    }

    @AfterTest fun tearDown() {
        scope.cancel()
        db.close()
    }

    private fun settler(handle: SavedStateHandle) = SaveSettler(journal, handle, clock, KEY, EntryKind.ENTRY, scope) { steps.trySend(it) }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun nextStep() = await { steps.receive() }

    private fun save(text: String): Long =
        assertIs<DataResult.Success<Long>>(await { journal.saveEntry(null, EntryDraft(text = text, mood = null, occurredAt = now)) }).data

    /** What Android kept of a form killed while it saved [text]. */
    private fun killedWhileSaving(text: String) = SavedStateHandle().also { settler(it).started(text, null, now) }

    @Test fun aSaveThatLandedIsFoundAndItsMarkerKept() {
        val handle = killedWhileSaving("walk home")
        val id = save("walk home")
        settler(handle).restore()
        assertEquals(Settling.Checking, nextStep())
        assertEquals(Settling.Saved(id, "walk home".hashCode()), nextStep())
        // Another kill before the form closes must find it too.
        assertTrue(handle.contains(KEY))
    }

    @Test fun aSaveThatNeverLandedGivesTheFormBack() {
        val handle = killedWhileSaving("walk home")
        save("something else")
        settler(handle).restore()
        assertEquals(Settling.Checking, nextStep())
        assertEquals(Settling.NotSaved, nextStep())
        assertFalse(handle.contains(KEY))
    }

    @Test fun aFailedLookupKeepsTheMarkerAndCanAskAgain() {
        val handle = killedWhileSaving("walk home")
        val id = save("walk home")
        await { db.useWriterConnection { it.execSQL("ALTER TABLE entries RENAME TO entries_gone") } }
        val settler = settler(handle)
        settler.restore()
        assertEquals(Settling.Checking, nextStep())
        assertEquals(Settling.Failed, nextStep())
        assertTrue(handle.contains(KEY))

        await { db.useWriterConnection { it.execSQL("ALTER TABLE entries_gone RENAME TO entries") } }
        settler.checkAgain()
        assertEquals(Settling.Checking, nextStep())
        assertEquals(Settling.Saved(id, "walk home".hashCode()), nextStep())
    }

    @Test fun nothingIsReportedWithoutAReadableMarker() {
        val unreadable = SavedStateHandle(mapOf(KEY to "not a marker"))
        settler(unreadable).restore()
        settler(SavedStateHandle()).restore()
        assertNull(steps.tryReceive().getOrNull())
        assertFalse(unreadable.contains(KEY))
    }

    @Test fun aFailedFirstSaveLeavesNoMarker() {
        val handle = SavedStateHandle()
        val settler = settler(handle)
        assertTrue(settler.started("walk home", null, now))
        settler.failed()
        assertFalse(handle.contains(KEY))
        assertTrue(settler.started("walk home", null, now), "still the first save")
    }

    /** The entry was created by the first save, so a later one must still look from there; if it fails, the first one's text counts again. */
    @Test fun aLaterSaveKeepsTheFirstStartAndAFailedOnePutsTheMarkerBack() {
        val handle = SavedStateHandle()
        val settler = settler(handle)
        settler.started("lunch with @nobody", null, now)
        val first = handle.get<String>(KEY)
        time = now + 5.minutes
        assertFalse(settler.started("lunch with nobody", 0.5, now))
        val later = SaveMarker.decode(handle.get<String>(KEY))
        assertEquals(SaveMarker(now.toEpochMilliseconds(), "lunch with nobody".hashCode(), 0.5, now.toEpochMilliseconds()), later)
        settler.failed()
        assertEquals(first, handle.get<String>(KEY))
    }
}
