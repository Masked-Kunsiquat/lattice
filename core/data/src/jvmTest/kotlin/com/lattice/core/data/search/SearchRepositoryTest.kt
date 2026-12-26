package com.lattice.core.data.search

import androidx.room.execSQL
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.RepoFixture
import com.lattice.core.data.repository.ok
import com.lattice.core.data.repository.writeTransaction
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

class SearchRepositoryTest {
    private val f = RepoFixture()
    private val search = SearchRepository(f.db, f.journal)

    @AfterTest fun tearDown() = f.close()

    private fun at(iso: String): Instant = Instant.parse(iso)

    private suspend fun entry(text: String, iso: String = "2026-12-01T10:00:00Z", mood: Mood? = null): Long =
        ok(f.journal.saveEntry(null, EntryDraft(text, mood, at(iso))))

    /** A check-in saved at [iso] (the clock's now), with [taps] and [with]. */
    private suspend fun checkIn(iso: String, taps: List<TrackerTap> = emptyList(), with: List<Long> = emptyList(), note: String = ""): Long =
        ok(
            JournalRepository(f.db, FixedAppClock(at(iso)), InMemoryPhotoStore())
                .saveEntry(null, EntryDraft(note, Mood(0.0, null), taps = taps, with = with.map { WithPerson(it, null) })),
        )

    private suspend fun ids(filter: SearchFilter): List<Long> = ok(search.search(filter)).map { it.id }

    @Test fun textFindsByWordPrefixNewestFirst() = runBlocking {
        val older = entry("Long walk by the river", "2026-12-01T10:00:00Z")
        val newer = entry("walked home late", "2026-12-02T10:00:00Z")
        entry("Quiet evening", "2026-12-03T10:00:00Z")
        assertEquals(listOf(newer, older), ids(SearchFilter(text = "walk")))
    }

    @Test fun accentsAndCaseAreIgnored() = runBlocking {
        val cafe = entry("Met at the café")
        val plain = entry("Another cafe stop", "2026-12-02T10:00:00Z")
        for (typed in listOf("cafe", "CAFÉ", "Café")) {
            assertEquals(setOf(cafe, plain), ids(SearchFilter(text = typed)).toSet(), typed)
        }
    }

    @Test fun punctuationNeverFails() = runBlocking {
        entry("A plain day")
        for (typed in listOf("\"", "*", "-x", "OR", "NEAR(", "(", "🙂", "   ", "a\"b", "\"hi there", "rain OR sun")) {
            assertIs<DataResult.Success<*>>(search.search(SearchFilter(text = typed)), typed)
            assertIs<DataResult.Success<*>>(search.count(SearchFilter(text = typed)), typed)
        }
        // A quote or star alone is no word, so nothing to search for.
        assertEquals(0, ok(search.count(SearchFilter(text = "\""))))
        assertEquals(0, ok(search.count(SearchFilter(text = "*"))))
        // OR is a word like any other: every word must be there.
        val both = entry("rain or sun", "2026-12-02T10:00:00Z")
        entry("rain and sun", "2026-12-03T10:00:00Z")
        assertEquals(listOf(both), ids(SearchFilter(text = "rain OR sun")))
    }

    @Test fun trailingPunctuationStillMatchesAPrefix() = runBlocking {
        val id = entry("Walking home")
        assertEquals(listOf(id), ids(SearchFilter(text = "walk.")))
    }

    @Test fun aLimitOutsideTheRangeIsClamped() = runBlocking {
        repeat(3) { entry("walk $it", "2026-12-0${it + 1}T10:00:00Z") }
        assertEquals(1, ok(search.search(SearchFilter(text = "walk"), limit = -1)).size)
        assertEquals(1, ok(search.search(SearchFilter(text = "walk"), limit = 0)).size)
    }

    @Test fun aPastedNoteStillSearches() = runBlocking {
        val id = entry("word1 word2 and more")
        val pasted = (1..5000).joinToString(" ") { "word$it" }
        assertIs<DataResult.Success<*>>(search.search(SearchFilter(text = pasted)))
        // Only the first 32 words count, and word3..word32 are not in the entry.
        assertEquals(emptyList(), ids(SearchFilter(text = pasted)))
        assertEquals(listOf(id), ids(SearchFilter(text = "word1 word2")))
    }

    @Test fun oddCharactersStillSearch() = runBlocking {
        val cjk = entry("Visited \uD840\uDC00 temple")
        assertEquals(listOf(cjk), ids(SearchFilter(text = "\uD840\uDC00")))
        assertIs<DataResult.Success<*>>(search.search(SearchFilter(text = "foo\u0000bar")))
        val decomposed = entry("ca\u0301fe stop", "2026-12-02T10:00:00Z")
        assertEquals(listOf(decomposed), ids(SearchFilter(text = "cafe")))
    }

    @Test fun usedTokensMostUsedFirst() = runBlocking {
        entry("Bench ~park", "2026-12-01T10:00:00Z")
        entry("Swings ~park +work", "2026-12-02T10:00:00Z")
        entry("Kites ~park", "2026-12-03T10:00:00Z")
        entry("Sofa ~home +work", "2026-12-04T10:00:00Z")
        assertEquals(listOf("park", "home"), ok(search.usedTokens(ContextKind.PLACE)))
        assertEquals(listOf("work"), ok(search.usedTokens(ContextKind.CONTEXT)))
    }

    @Test fun emptyFilterReturnsNothing() = runBlocking {
        entry("Something")
        assertEquals(emptyList(), ids(SearchFilter()))
        assertEquals(0, ok(search.count(SearchFilter(text = "  "))))
    }

    @Test fun withMentionedAndEitherDiffer() = runBlocking {
        val mira = ok(f.people.create("Mira Stone", "mira"))
        val with = checkIn("2026-12-01T09:00:00Z", with = listOf(mira))
        val mentioned = entry("Called @mira about the trip", "2026-12-02T10:00:00Z")
        entry("Nobody today", "2026-12-03T10:00:00Z")
        assertEquals(listOf(with), ids(SearchFilter(people = listOf(PersonFilter(mira, PersonFilter.How.WITH)))))
        assertEquals(listOf(mentioned), ids(SearchFilter(people = listOf(PersonFilter(mira, PersonFilter.How.MENTIONED)))))
        assertEquals(listOf(mentioned, with), ids(SearchFilter(people = listOf(PersonFilter(mira, PersonFilter.How.EITHER)))))
    }

    // Rows show a handle as its person's name (#129), so typing the name you see finds the mentions (#143).
    @Test fun aShownNameFindsTheEntriesThatMentionThePerson() = runBlocking {
        ok(f.people.create("Mira Stone", "mira"))
        val mentioned = entry("Called @mira about the trip", "2026-12-01T10:00:00Z")
        val wall = entry("Fixed the stone wall", "2026-12-02T10:00:00Z")
        entry("Nobody today", "2026-12-03T10:00:00Z")
        for (typed in listOf("Stone", "sto", "mira stone")) {
            assertEquals(listOf(wall, mentioned).filter { typed != "mira stone" || it == mentioned }, ids(SearchFilter(text = typed)), typed)
        }
        assertEquals(2, ok(search.count(SearchFilter(text = "Stone"))))
    }

    @Test fun aNameWordStillNeedsTheOtherWords() = runBlocking {
        ok(f.people.create("Mira Stone", "mira"))
        val trip = entry("Called @mira about the trip", "2026-12-01T10:00:00Z")
        entry("Called @mira about dinner", "2026-12-02T10:00:00Z")
        entry("A trip alone", "2026-12-03T10:00:00Z")
        assertEquals(listOf(trip), ids(SearchFilter(text = "Stone trip")))
        assertEquals(1, ok(search.count(SearchFilter(text = "Stone trip"))))
    }

    @Test fun aQuotedNameFindsItsMentions() = runBlocking {
        ok(f.people.create("Mira Stone", "mira"))
        val mentioned = entry("Called @mira", "2026-12-01T10:00:00Z")
        entry("Mira went to Stone Lake", "2026-12-02T10:00:00Z")
        assertEquals(listOf(mentioned), ids(SearchFilter(text = "\"mira stone\"")))
    }

    @Test fun archivedPeopleAndOldHandlesCount() = runBlocking {
        val id = ok(f.people.create("Mira Stone", "ms"))
        val old = entry("Saw @ms at the market", "2026-12-01T10:00:00Z")
        ok(f.people.rename(id, "Mira Stone", "mira"))
        ok(f.people.setArchived(id, true))
        assertEquals(listOf(old), ids(SearchFilter(text = "Stone")))
    }

    @Test fun aNameMatchFoldsCaseAndAccentsAsTheIndexDoes() = runBlocking {
        ok(f.people.create("Zoë Ñandú", "zoe"))
        val mentioned = entry("Lunch with @zoe", "2026-12-01T10:00:00Z")
        for (typed in listOf("nandu", "ÑANDÚ", "zoë nan")) {
            assertEquals(listOf(mentioned), ids(SearchFilter(text = typed)), typed)
        }
    }

    @Test fun moodRangeUsesEachEntrysMood() = runBlocking {
        val awful = entry("one", "2026-12-01T10:00:00Z", Mood(-0.8, null))
        val bad = entry("two", "2026-12-02T10:00:00Z", Mood(-0.3, null))
        entry("three", "2026-12-03T10:00:00Z", Mood(0.6, null))
        entry("four", "2026-12-04T10:00:00Z", null)
        assertEquals(listOf(bad, awful), ids(SearchFilter(mood = MoodRange(Face.AWFUL, Face.BAD))))
    }

    @Test fun trackerConditionsArePerDay() = runBlocking {
        val sleep = f.trackerId("sleep")
        val coffee = f.trackerId("coffee")
        // Day A: sleep logged in the morning; the evening entry has no events.
        val aMorning = checkIn("2026-12-01T08:00:00Z", taps = listOf(TrackerTap(sleep, 5.0)))
        val aEvening = entry("Tired evening", "2026-12-01T20:00:00Z")
        // Day B: two coffees in two check-ins, and a full night.
        val b1 = checkIn("2026-12-02T08:00:00Z", taps = listOf(TrackerTap(coffee, null), TrackerTap(sleep, 8.0)))
        val b2 = checkIn("2026-12-02T15:00:00Z", taps = listOf(TrackerTap(coffee, null)))
        // Day C: nothing logged.
        val c = entry("Quiet day", "2026-12-03T10:00:00Z")

        assertEquals(setOf(aMorning, aEvening), ids(SearchFilter(trackers = listOf(TrackerCondition(sleep, TrackerTest.Below(6.0))))).toSet())
        assertEquals(setOf(b1, b2), ids(SearchFilter(trackers = listOf(TrackerCondition(coffee, TrackerTest.AtLeast(2.0))))).toSet())
        assertEquals(setOf(b1, b2), ids(SearchFilter(trackers = listOf(TrackerCondition(coffee, TrackerTest.Had)))).toSet())
        assertEquals(setOf(aMorning, aEvening, c), ids(SearchFilter(trackers = listOf(TrackerCondition(coffee, TrackerTest.DidNotHave)))).toSet())
        // Both conditions must hold.
        assertEquals(
            setOf(aMorning, aEvening),
            ids(SearchFilter(trackers = listOf(TrackerCondition(sleep, TrackerTest.Below(6.0)), TrackerCondition(coffee, TrackerTest.DidNotHave)))).toSet(),
        )
    }

    /** A value tracker's amount is its real values: a bare `#sleep` is never an hour (#124), as in Insights. */
    @Test fun aValueTrackerCountsOnlyRealValues() = runBlocking {
        val sleep = f.trackerId("sleep")
        val coffee = f.trackerId("coffee")
        // Day X: 6 h and a bare sleep tap, and two bare coffees. Day Y: only a bare sleep tap. Day Z: 8 h.
        val x =
            checkIn("2026-12-01T08:00:00Z", taps = listOf(TrackerTap(sleep, 6.0), TrackerTap(sleep, null), TrackerTap(coffee, null), TrackerTap(coffee, null)))
        val y = checkIn("2026-12-02T08:00:00Z", taps = listOf(TrackerTap(sleep, null)))
        val z = checkIn("2026-12-03T08:00:00Z", taps = listOf(TrackerTap(sleep, 8.0)))
        fun sleepIs(test: TrackerTest) = SearchFilter(trackers = listOf(TrackerCondition(sleep, test)))

        assertEquals(setOf(z), ids(sleepIs(TrackerTest.AtLeast(7.0))).toSet())
        assertEquals(setOf(x), ids(sleepIs(TrackerTest.Below(7.0))).toSet())
        assertEquals(setOf(x, z), ids(sleepIs(TrackerTest.AtLeast(1.0))).toSet())
        assertEquals(setOf(x, y, z), ids(sleepIs(TrackerTest.Had)).toSet())
        // A count tracker still counts each bare tap as 1, in the same filter.
        assertEquals(
            setOf(x),
            ids(SearchFilter(trackers = listOf(TrackerCondition(sleep, TrackerTest.Below(7.0)), TrackerCondition(coffee, TrackerTest.AtLeast(2.0))))).toSet(),
        )
        assertEquals(1, ok(search.count(sleepIs(TrackerTest.AtLeast(7.0)))))
    }

    @Test fun placesAreAnyContextsAreAll() = runBlocking {
        val home = entry("Reading ~home +rain", "2026-12-01T10:00:00Z")
        val work = entry("Long meeting ~work +rain +tired", "2026-12-02T10:00:00Z")
        entry("Walk ~park", "2026-12-03T10:00:00Z")
        assertEquals(listOf(work, home), ids(SearchFilter(places = setOf("home", "work"))))
        assertEquals(listOf(work), ids(SearchFilter(contexts = setOf("rain", "tired"))))
    }

    @Test fun kindAndDatesNarrow() = runBlocking {
        val first = entry("first", "2026-12-01T10:00:00Z")
        val second = entry("second", "2026-12-02T10:00:00Z")
        val third = entry("third", "2026-12-03T10:00:00Z")
        val checkIn = checkIn("2026-12-02T09:00:00Z")
        // As v0.4.0 stored it: nothing writes this kind any more (#180).
        f.db.useWriterConnection { it.execSQL("UPDATE entries SET kind = 'checkin' WHERE id = $checkIn") }
        val dates = DateRange(LocalDate(2026, 12, 2), LocalDate(2026, 12, 3))
        assertEquals(listOf(third, second, checkIn), ids(SearchFilter(dates = dates)))
        assertEquals(listOf(third, second), ids(SearchFilter(dates = dates, kind = EntryKind.ENTRY)))
        assertEquals(listOf(checkIn), ids(SearchFilter(kind = EntryKind.CHECKIN)))
        assertTrue(first !in ids(SearchFilter(dates = dates)))
    }

    @Test fun countMatchesSearch() = runBlocking {
        repeat(120) { i -> entry("walk number $i", "2026-11-%02dT%02d:00:00Z".format(1 + i / 24, i % 24)) }
        repeat(10) { i -> entry("swim $i", "2026-10-01T00:00:00Z") }
        val filter = SearchFilter(text = "walk", kind = EntryKind.ENTRY)
        assertEquals(120, ok(search.count(filter)))
        val pages = listOf(0, 50, 100).map { ok(search.search(filter, limit = 50, offset = it)) }
        assertEquals(listOf(50, 50, 20), pages.map { it.size })
        val all = pages.flatten()
        assertEquals(120, all.map { it.id }.toSet().size)
        assertEquals(all.sortedByDescending { it.occurredAt }, all)
    }

    @Test fun indexFollowsEditsDeletesAndRestores() = runBlocking {
        val id = entry("Morning walk")
        ok(f.journal.saveEntry(id, EntryDraft("Morning swim", null, at("2026-12-01T10:00:00Z"))))
        assertEquals(emptyList(), ids(SearchFilter(text = "walk")))
        assertEquals(listOf(id), ids(SearchFilter(text = "swim")))
        ok(f.journal.delete(id))
        assertEquals(emptyList(), ids(SearchFilter(text = "swim")))

        // A restore into another database.
        entry("Kayak trip")
        val doc = BackupRepository(f.db, f.clock).snapshot()
        val other = RepoFixture()
        try {
            // Over rows of its own, one with the same id but other text: the index follows the restored text.
            other.journal.saveEntry(null, EntryDraft("Canoe trip", null, at("2026-12-01T10:00:00Z")))
            other.journal.saveEntry(null, EntryDraft("Rowing", null, at("2026-12-02T10:00:00Z")))
            ok(BackupRepository(other.db, other.clock).replaceAll(doc))
            val there = SearchRepository(other.db, other.journal)
            assertEquals(1, ok(there.search(SearchFilter(text = "kayak"))).size)
            assertEquals(0, ok(there.search(SearchFilter(text = "canoe"))).size)
            assertEquals(0, ok(there.search(SearchFilter(text = "rowing"))).size)
        } finally {
            other.close()
        }

        // The Daylio path.
        val imported = f.db.writeTransaction {
            f.journal.insertImportedCheckIn(
                occurredAtMs = at("2026-11-20T10:00:00Z").toEpochMilliseconds(),
                localDate = LocalDate(2026, 11, 20),
                mood = Mood(0.5, null),
                note = "Imported picnic",
                taps = emptyList(),
                photos = emptyList(),
                nowMs = 0,
            )
        }
        assertEquals(listOf(imported), ids(SearchFilter(text = "picnic")))
    }

    @Test fun textOnlyUsesTheIndex() = runBlocking {
        entry("Morning walk")
        val query = buildSearchQuery(SearchFilter(text = "walk"), limit = 50, offset = 0)
        val plan = f.db.useReaderConnection { c ->
            c.usePrepared("EXPLAIN QUERY PLAN " + query.sql) { s ->
                query.getBindingFunction().invoke(s)
                buildList { while (s.step()) add(s.getText(3)) }
            }
        }
        assertTrue(plan.none { it.startsWith("SCAN e") || it.startsWith("SCAN entries") }, plan.toString())
    }
}
