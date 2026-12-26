package com.lattice.core.data.repository

import androidx.room.useReaderConnection
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/** `JournalRepository.saveEntry` with taps and people, on an existing entry (#162): only tap events and contacts are replaced, text rows rebuilt. */
class CheckInUpdateTest {
    private lateinit var f: RepoFixture
    private val journal get() = f.journal
    private val people get() = f.people
    private val trackers get() = f.trackers
    private var sam = 0L
    private var ada = 0L
    private var walk = 0L
    private var coffee = 0L

    @BeforeTest
    fun setUp() = runTest {
        f = RepoFixture()
        sam = ok(people.create("Sam", "sam"))
        ada = ok(people.create("Ada", "ada"))
        walk = f.trackerId("walk")
        coffee = f.trackerId("coffee")
    }

    @AfterTest
    fun tearDown() = f.close()

    /** "source:tag:value" for every event of [id], in insertion order. */
    private suspend fun events(id: Long): List<String> = f.db.useReaderConnection { c ->
        c.usePrepared(
            "SELECT ev.source, t.tag, ev.value FROM tracker_events ev JOIN trackers t ON t.id = ev.tracker_id WHERE ev.entry_id = ? ORDER BY ev.id",
        ) { s ->
            s.bindLong(1, id)
            buildList { while (s.step()) add("${s.getText(0)}:${s.getText(1)}:${if (s.isNull(2)) "-" else s.getDouble(2).toString()}") }
        }
    }

    /** "personId:mode" for every contact of [id]. */
    private suspend fun contacts(id: Long): Set<String> = f.db.useReaderConnection { c ->
        c.usePrepared("SELECT person_id, mode FROM entry_contacts WHERE entry_id = ?") { s ->
            s.bindLong(1, id)
            buildSet { while (s.step()) add("${s.getLong(0)}:${if (s.isNull(1)) "-" else s.getText(1)}") }
        }
    }

    private fun draft(
        taps: List<TrackerTap> = emptyList(),
        with: List<WithPerson> = emptyList(),
        note: String = "",
        mood: Mood = Mood(0.5, null),
        photos: List<PhotoRef>? = null,
        at: Instant? = null,
    ) = EntryDraft(note, mood, at, photos = photos, taps = taps, with = with)

    @Test fun aNoteOnlyUpdateKeepsAnOffBoardTapAndAnArchivedContact() = runTest {
        val sauna = trackers.ensureTags(listOf("sauna")).getValue("sauna")
        val id =
            ok(
                journal.saveEntry(
                    null,
                    draft(listOf(TrackerTap(sauna, null), TrackerTap(walk, null)), listOf(WithPerson(sam, ContactMode.CALL)), "first"),
                    EntryKind.CHECKIN,
                ),
            )
        ok(trackers.setArchived(walk, true))
        ok(people.setArchived(sam, true))
        val before = events(id)

        ok(journal.saveEntry(id, draft(listOf(TrackerTap(sauna, null), TrackerTap(walk, null)), listOf(WithPerson(sam, ContactMode.CALL)), "second")))

        assertEquals(before, events(id))
        assertEquals(setOf("$sam:call"), contacts(id))
        val item = journal.item(id).first()!!
        assertEquals("second", item.text)
        assertEquals(EntryKind.CHECKIN, item.kind)
    }

    @Test fun unmarkingRemovesExactlyThoseRowsAndTextNeverBecomesTapOrContact() = runTest {
        val id = ok(
            journal.saveEntry(
                null,
                draft(listOf(TrackerTap(walk, null), TrackerTap(coffee, 2.0)), listOf(WithPerson(sam, null), WithPerson(ada, ContactMode.IN_PERSON))),
            ),
        )
        ok(journal.saveEntry(id, draft(listOf(TrackerTap(walk, null)), listOf(WithPerson(ada, ContactMode.IN_PERSON)), "#coffee(2) @sam")))

        assertEquals(listOf("tap:walk:-", "text:coffee:2.0"), events(id).sorted())
        assertEquals(setOf("$ada:in_person"), contacts(id))
        val item = journal.item(id).first()!!
        assertEquals(listOf(sam), item.mentioned.map { it.id })
        assertEquals(listOf(ada), item.withPeople.map { it.id })
        assertEquals(EventSource.TEXT, item.trackers.single { it.tag == "coffee" }.source)
    }

    @Test fun aSecondUpdateWithTheSameValuesWritesTheSameRows() = runTest {
        val id = ok(journal.saveEntry(null, draft(listOf(TrackerTap(coffee, 3.0)), listOf(WithPerson(sam, ContactMode.MESSAGES)), "#walk")))
        val d = draft(listOf(TrackerTap(coffee, 3.0)), listOf(WithPerson(sam, ContactMode.MESSAGES)), "#walk")
        ok(journal.saveEntry(id, d))
        val once = events(id).sorted() to contacts(id)
        ok(journal.saveEntry(id, d))
        assertEquals(once, events(id).sorted() to contacts(id))
        assertEquals(1, journal.timeline().first().size)
    }

    @Test fun movingTheTimeAcrossMidnightMovesTheDate() = runTest {
        val id = ok(journal.saveEntry(null, draft()))
        ok(journal.saveEntry(id, draft(at = NOON - 13.hours)))
        val item = journal.item(id).first()!!
        assertEquals(LocalDate(2026, 12, 3), item.localDate)
        assertEquals(NOON - 13.hours, item.occurredAt)
    }

    @Test fun keepingTheTimeKeepsTheStoredDate() = runTest {
        val at = Instant.parse("2026-12-05T03:30:00Z")
        val utc = JournalRepository(f.db, FixedAppClock(at, TimeZone.UTC), InMemoryPhotoStore())
        val id = ok(utc.saveEntry(null, draft()))
        // The same instant is the 4th in Chicago, but an edit that keeps the time keeps the stored date.
        val chicago = JournalRepository(f.db, FixedAppClock(at, TimeZone.of("America/Chicago")), InMemoryPhotoStore())
        ok(chicago.saveEntry(id, draft(note = "edited", at = at)))
        assertEquals(LocalDate(2026, 12, 5), chicago.item(id).first()!!.localDate)
    }

    @Test fun aNullTimeKeepsTheStoredTime() = runTest {
        val id = ok(journal.saveEntry(null, draft(at = NOON - 2.days)))
        ok(journal.saveEntry(id, draft(note = "x")))
        val item = journal.item(id).first()!!
        assertEquals(NOON - 2.days, item.occurredAt)
        assertEquals(LocalDate(2026, 12, 2), item.localDate)
    }

    @Test fun aNewCheckInAtYesterdayLandsOnYesterdayAndFindSavedFindsIt() = runTest {
        val since = f.clock.now()
        val at = NOON - 1.days
        val id = ok(journal.saveEntry(null, draft(note = "late", at = at), EntryKind.CHECKIN))
        val item = journal.item(id).first()!!
        assertEquals(LocalDate(2026, 12, 3), item.localDate)
        assertEquals(at, item.occurredAt)
        assertEquals(id, ok(journal.findSaved(since, EntryKind.CHECKIN, "late".hashCode(), 0.5, at)))
    }

    @Test fun updatingAMissingEntryIsNotFound() = runTest {
        val result = journal.saveEntry(999, draft())
        assertIs<AppError.DatabaseError.NotFound>((result as DataResult.Error).throwable)
    }

    @Test fun theKindIsKeptAsStored() = runTest {
        val id = ok(journal.saveEntry(null, EntryDraft("words", null, NOON)))
        ok(journal.saveEntry(id, draft(note = "words")))
        assertEquals(EntryKind.ENTRY, journal.item(id).first()!!.kind)
    }

    @Test fun aPhotoListReplacesAndNullKeeps() = runTest {
        val store = InMemoryPhotoStore()
        val repo = JournalRepository(f.db, f.clock, store)
        val a = ok(store.add(byteArrayOf(1)))
        val b = ok(store.add(byteArrayOf(2)))
        val refA = PhotoRef(a.fileName, a.width, a.height)
        val refB = PhotoRef(b.fileName, b.width, b.height)
        val id = ok(repo.saveEntry(null, draft(photos = listOf(refA, refB))))
        ok(repo.saveEntry(id, draft(note = "kept")))
        assertEquals(listOf(refA, refB), repo.item(id).first()!!.photos)
        ok(repo.saveEntry(id, draft(photos = listOf(refB))))
        assertEquals(listOf(refB), repo.item(id).first()!!.photos)
        assertFalse(store.exists(a.fileName))
        assertTrue(store.exists(b.fileName))
    }

    @Test fun aFailedUpdateChangesNothing() = runTest {
        val id = ok(journal.saveEntry(null, draft(listOf(TrackerTap(walk, null)), listOf(WithPerson(sam, ContactMode.CALL)), "kept")))
        val result = journal.saveEntry(id, draft(listOf(TrackerTap(9_999, null)), emptyList(), "lost #sauna"))
        assertIs<DataResult.Error>(result)
        assertEquals(listOf("tap:walk:-"), events(id))
        assertEquals(setOf("$sam:call"), contacts(id))
        assertEquals("kept", journal.item(id).first()!!.text)
    }
}
