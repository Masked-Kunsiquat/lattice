package com.lattice.core.data.repository

import androidx.room.useReaderConnection
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.TrackerDay
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

class JournalRepositoryTest {

    private lateinit var f: RepoFixture
    private val clock get() = f.clock
    private val journal get() = f.journal
    private val people get() = f.people
    private val trackers get() = f.trackers
    private var samId = 0L
    private var walkId = 0L

    @BeforeTest
    fun setUp() = runTest {
        f = RepoFixture()
        samId = ok(people.create("Sam", "sam"))
        walkId = f.trackerId("walk")
    }

    @AfterTest
    fun tearDown() = f.close()

    private suspend fun contextRows(entryId: Long): List<String> = f.db.useReaderConnection { c ->
        c.usePrepared("SELECT kind || ':' || value FROM entry_contexts WHERE entry_id = ? ORDER BY 1") { s ->
            s.bindLong(1, entryId)
            buildList { while (s.step()) add(s.getText(0)) }
        }
    }

    // --- Brief tests ---

    @Test fun mentionIsNeverContact() = runTest {
        journal.saveEntry(null, EntryDraft("Thinking about @sam", null, clock.now()))
        val page = people.page(samId).first()!!
        assertEquals(1, page.mentionedIn.size)
        assertTrue(page.withHistory.isEmpty())
        assertNull(page.lastWith)
    }

    @Test fun withTapIsContact() = runTest {
        journal.saveEntry(null, EntryDraft("", Mood(0.5, null), with = listOf(WithPerson(samId, ContactMode.CALL))))
        assertEquals(clock.today(), people.page(samId).first()!!.lastWith)
    }

    @Test fun contactModesReadsEachContactsMode() = runTest {
        val zoe = ok(people.create("Zoe", "zoe"))
        val id = ok(
            journal.saveEntry(null, EntryDraft("", Mood(0.5, null), with = listOf(WithPerson(samId, ContactMode.CALL), WithPerson(zoe, null)))),
        )
        assertEquals(mapOf(samId to ContactMode.CALL, zoe to null), journal.contactModes(id).first())
    }

    @Test fun contactModesIsEmptyForAnEntryWithNoContacts() = runTest {
        val id = ok(journal.saveEntry(null, EntryDraft("Thinking about @sam", null, clock.now())))
        assertEquals(emptyMap(), journal.contactModes(id).first())
    }

    @Test fun localDateIsFixedAtWriteTime() = runTest {
        // 2026-12-05T03:30Z written in America/Chicago is 2026-12-04
        val at = Instant.parse("2026-12-05T03:30:00Z")
        val chicagoJournal = JournalRepository(f.db, FixedAppClock(at, TimeZone.of("America/Chicago")), InMemoryPhotoStore())
        val utcJournal = JournalRepository(f.db, FixedAppClock(at, TimeZone.UTC), InMemoryPhotoStore())
        val draft = EntryDraft("", Mood(0.0, null), taps = emptyList(), with = emptyList())
        val id = (chicagoJournal.saveEntry(null, draft) as DataResult.Success).data
        assertEquals(LocalDate(2026, 12, 4), utcJournal.item(id).first()!!.localDate) // same db, UTC clock
    }

    @Test fun editRebuildsTextDerivedRowsOnly() = runTest {
        val id = ok(
            journal.saveEntry(
                null,
                EntryDraft("@sam #coffee(2) +work ~home", Mood(0.0, 0.0), taps = listOf(TrackerTap(walkId, null)), with = listOf(WithPerson(samId, null))),
            ),
        )
        val before = journal.item(id).first()!!
        assertEquals(setOf("walk", "coffee"), before.trackers.map { it.tag }.toSet())
        assertEquals(listOf(samId), before.mentioned.map { it.id })
        assertEquals(listOf("context:work", "place:home"), contextRows(id))

        journal.saveEntry(id, EntryDraft("just tired", Mood(0.0, 0.0), clock.now()))
        val item = journal.item(id).first()!!
        assertEquals(listOf("walk"), item.trackers.map { it.tag })
        assertTrue(item.mentioned.isEmpty())
        assertEquals(listOf(samId), item.withPeople.map { it.id })
        assertEquals(EventSource.TAP, item.trackers.single().source)
        assertTrue(contextRows(id).isEmpty())
    }

    @Test fun unknownTrackerTagIsCreatedOffBoard() = runTest {
        journal.saveEntry(null, EntryDraft("#sauna(20)", null, clock.now()))
        val sauna = trackers.all().first().single { it.tag == "sauna" }
        assertFalse(sauna.onBoard)
        assertEquals(TrackerKind.VALUE, sauna.kind)
    }

    // --- Additional coverage ---

    @Test fun unknownTagWithoutValueIsToggle() = runTest {
        val id = ok(journal.saveEntry(null, EntryDraft("#sauna", null, clock.now())))
        val sauna = trackers.all().first().single { it.tag == "sauna" }
        assertEquals(TrackerKind.TOGGLE, sauna.kind)
        assertFalse(sauna.onBoard)
        assertEquals(listOf("sauna"), journal.item(id).first()!!.trackers.map { it.tag })
        assertFalse(trackers.board().first().any { it.tag == "sauna" })
    }

    @Test fun textTrackerValueIsStored() = runTest {
        val id = ok(journal.saveEntry(null, EntryDraft("#coffee(2)", null, clock.now())))
        val use = journal.item(id).first()!!.trackers.single()
        assertEquals("coffee", use.tag)
        assertEquals(2.0, use.value)
        assertEquals(EventSource.TEXT, use.source)
    }

    @Test fun editingOnlyTheTextKeepsKindMoodTapsAndContacts() = runTest {
        val draft = EntryDraft("a", Mood(0.5, -1.0), taps = listOf(TrackerTap(walkId, null)), with = listOf(WithPerson(samId, ContactMode.IN_PERSON)))
        val id = ok(journal.saveEntry(null, draft, EntryKind.CHECKIN))
        journal.saveEntry(id, EntryDraft("b", Mood(0.5, -1.0), clock.now()))
        val item = journal.item(id).first()!!
        assertEquals(EntryKind.CHECKIN, item.kind)
        assertEquals(Mood(0.5, -1.0), item.mood)
        assertEquals("b", item.text)
        assertEquals(listOf(samId), item.withPeople.map { it.id })
        assertEquals(listOf(walkId), item.trackers.map { it.trackerId })
    }

    @Test fun editingCheckInWithoutMoodIsRejected() = runTest {
        val id = ok(journal.saveEntry(null, EntryDraft("a", Mood(0.5, null)), EntryKind.CHECKIN))
        val result = journal.saveEntry(id, EntryDraft("b", null, clock.now()))
        assertEquals(
            InputProblem.CHECKIN_NEEDS_MOOD,
            assertIs<AppError.ValidationError.Refused>((result as DataResult.Error).throwable).problem,
        )
        assertEquals("a", journal.item(id).first()!!.text)
    }

    @Test fun aNewCheckInWithoutMoodIsRejected() = runTest {
        val result = journal.saveEntry(null, EntryDraft("a", null), EntryKind.CHECKIN)
        assertEquals(
            InputProblem.CHECKIN_NEEDS_MOOD,
            assertIs<AppError.ValidationError.Refused>((result as DataResult.Error).throwable).problem,
        )
        assertEquals(emptyList(), journal.timeline().first())
    }

    @Test fun editKeepsStoredLocalDateWhenOccurredAtUnchanged() = runTest {
        // Written in UTC at 03:30Z on the 5th: local date 2026-12-05.
        val at = Instant.parse("2026-12-05T03:30:00Z")
        val utc = JournalRepository(f.db, FixedAppClock(at, TimeZone.UTC), InMemoryPhotoStore())
        val id = ok(utc.saveEntry(null, EntryDraft("x", null, at)))
        // Edited after moving to Chicago: the same instant there is the 4th, but the date must not shift.
        val chicago = JournalRepository(f.db, FixedAppClock(at, TimeZone.of("America/Chicago")), InMemoryPhotoStore())
        chicago.saveEntry(id, EntryDraft("x edited", null, at))
        assertEquals(LocalDate(2026, 12, 5), chicago.item(id).first()!!.localDate)
    }

    @Test fun editRecomputesLocalDateWhenOccurredAtChanges() = runTest {
        val id = ok(journal.saveEntry(null, EntryDraft("x", null, NOON)))
        journal.saveEntry(id, EntryDraft("x", null, NOON + 24.hours))
        val item = journal.item(id).first()!!
        assertEquals(LocalDate(2026, 12, 5), item.localDate)
        assertEquals(NOON + 24.hours, item.occurredAt)
    }

    @Test fun newEntryUsesDraftOccurredAtForLocalDate() = runTest {
        val id = ok(journal.saveEntry(null, EntryDraft("x", null, NOON - 24.hours)))
        val item = journal.item(id).first()!!
        assertEquals(EntryKind.ENTRY, item.kind)
        assertNull(item.mood)
        assertEquals(LocalDate(2026, 12, 3), item.localDate)
    }

    @Test fun editMissingEntryIsNotFound() = runTest {
        val result = journal.saveEntry(999, EntryDraft("x", null, NOON))
        assertIs<AppError.DatabaseError.NotFound>((result as DataResult.Error).throwable)
    }

    @Test fun unknownHandlesListsOnlyUnresolved() = runTest {
        assertEquals(setOf("jo"), ok(journal.unknownHandles("@Sam and @jo")))
        assertTrue(ok(journal.unknownHandles("no handles")).isEmpty())
    }

    @Test fun unknownMentionIsSkippedAndTextKept() = runTest {
        val id = ok(journal.saveEntry(null, EntryDraft("met @jo and @sam", null, NOON)))
        val item = journal.item(id).first()!!
        assertEquals("met @jo and @sam", item.text)
        assertEquals(listOf(samId), item.mentioned.map { it.id })
    }

    @Test fun timelineIsNewestFirst() = runTest {
        val older = ok(journal.saveEntry(null, EntryDraft("old", null, NOON - 2.hours)))
        val newer = ok(journal.saveEntry(null, EntryDraft("new", null, NOON)))
        assertEquals(listOf(newer, older), journal.timeline().first().map { it.id })
    }

    @Test fun deleteRemovesEntryAndMissingIsNotFound() = runTest {
        val id =
            ok(journal.saveEntry(null, EntryDraft("@sam", Mood(0.0, null), taps = listOf(TrackerTap(walkId, null)), with = listOf(WithPerson(samId, null)))))
        assertIs<DataResult.Success<Unit>>(journal.delete(id))
        assertNull(journal.item(id).first())
        assertTrue(journal.timeline().first().isEmpty())
        assertIs<DataResult.Error>(journal.delete(id))
    }

    @Test fun failedCheckInWritesNothing() = runTest {
        // Tracker 9999 does not exist: the FK fails after the entry row was written, so all of it rolls back.
        val result = journal.saveEntry(null, EntryDraft("#sauna @sam", Mood(0.0, null), taps = listOf(TrackerTap(9999, null))))
        assertIs<DataResult.Error>(result)
        assertTrue(journal.timeline().first().isEmpty())
        assertFalse(trackers.all().first().any { it.tag == "sauna" })
    }

    // --- The check-in's "earlier today" (#47) ---

    @Test
    fun trackerDayAddsUpEveryEntryOnThatDay() = runTest {
        val coffee = f.trackerId("coffee")
        ok(journal.saveEntry(null, EntryDraft("", Mood(0.5, null), taps = listOf(TrackerTap(coffee, 2.0), TrackerTap(walkId, null)))))
        ok(journal.saveEntry(null, EntryDraft("", Mood(0.5, null), taps = listOf(TrackerTap(coffee, 1.0)))))
        // Yesterday's entry is not today's.
        ok(journal.saveEntry(null, EntryDraft("#coffee", null, NOON - 1.days)))
        val day = journal.trackerDay(clock.today()).first()
        assertEquals(setOf(coffee, walkId), day.keys)
        assertEquals(TrackerDay(events = 2, total = 3.0, last = 1.0), day[coffee])
        assertEquals(TrackerDay(events = 1, total = 1.0, last = null), day[walkId])
    }

    // --- A save that finished after the saved state was kept (#49) ---

    @Test
    fun findSavedMatchesOnlyAnEntryCreatedSince() = runTest {
        val since = clock.now()
        assertNull(ok(journal.findSaved(since, EntryKind.CHECKIN, "note".hashCode(), 0.5, null)))
        val id = ok(journal.saveEntry(null, EntryDraft("note", Mood(0.5, null)), EntryKind.CHECKIN))
        assertEquals(id, ok(journal.findSaved(since, EntryKind.CHECKIN, "note".hashCode(), 0.5, null)))
        assertNull(ok(journal.findSaved(since, EntryKind.CHECKIN, "other".hashCode(), 0.5, null)))
        assertNull(ok(journal.findSaved(since, EntryKind.CHECKIN, "note".hashCode(), -0.5, null)))
        assertNull(ok(journal.findSaved(since + 1.milliseconds, EntryKind.CHECKIN, "note".hashCode(), 0.5, null)))
        assertNull(ok(journal.findSaved(since, EntryKind.ENTRY, "note".hashCode(), 0.5, null)))
    }

    @Test
    fun findSavedMatchesAnEntryByItsTime() = runTest {
        val since = clock.now()
        val at = NOON - 2.days
        val id = ok(journal.saveEntry(null, EntryDraft("words", null, at)))
        assertEquals(id, ok(journal.findSaved(since, EntryKind.ENTRY, "words".hashCode(), null, at)))
        assertNull(ok(journal.findSaved(since, EntryKind.ENTRY, "words".hashCode(), null, at + 1.milliseconds)))
    }

    /** Every handle names its person, aliases and archived people included (#129: rows show names). */
    @Test
    fun handleNamesCoverEveryHandle() = runTest {
        val noor = ok(people.create("Noor Haddad", "noor"))
        ok(people.rename(noor, "Noor Haddad", "nh"))
        ok(people.setArchived(noor, true))
        val names = journal.handleNames().first()
        assertEquals("Noor Haddad", names["noor"])
        assertEquals("Noor Haddad", names["nh"])
    }
}
