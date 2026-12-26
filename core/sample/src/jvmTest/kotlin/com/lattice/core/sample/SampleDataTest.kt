package com.lattice.core.sample

import androidx.room.useReaderConnection
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

class SampleDataTest {
    private val now = Instant.parse("2026-12-11T06:00:00Z")
    private val zone = TimeZone.of("America/Chicago")
    private val today = now.toLocalDateTime(zone).date
    private val dbs = mutableListOf<LatticeDatabase>()

    @AfterTest fun tearDown() = dbs.forEach { it.close() }

    private fun db() = inMemoryLatticeDatabase().also { dbs += it }

    private fun seed(db: LatticeDatabase, store: PhotoStore = InMemoryPhotoStore()) = runBlocking {
        seedSampleData(db, store, now, zone, image = { byteArrayOf(it.toByte(), 1, 2) })
    }

    /** The debug command sent twice in a row. */
    @Test fun twoRunsAtOnceFillItOnce() = runBlocking {
        val db = db()
        val runs = List(2) {
            async(Dispatchers.Default) { seedSampleData(db, InMemoryPhotoStore(), now, zone, image = { byteArrayOf(it.toByte(), 1, 2) }) }
        }.awaitAll()
        assertEquals(1, runs.count { it is SampleDataResult.Added })
        assertEquals(1, runs.count { it == SampleDataResult.Refused })
    }

    private data class Row(
        val id: Long,
        val kind: String,
        val occurredAt: Long,
        val localDate: String,
        val valence: Double?,
        val energy: Double?,
        val text: String,
    )

    private fun entries(db: LatticeDatabase): List<Row> = runBlocking {
        db.useReaderConnection { c ->
            c.usePrepared("SELECT id, kind, occurred_at, local_date, valence, energy, text FROM entries ORDER BY occurred_at, id") { s ->
                buildList {
                    while (s.step()) {
                        add(
                            Row(
                                s.getLong(0),
                                s.getText(1),
                                s.getLong(2),
                                s.getText(3),
                                if (s.isNull(4)) null else s.getDouble(4),
                                if (s.isNull(5)) null else s.getDouble(5),
                                s.getText(6),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun count(db: LatticeDatabase, sql: String): Long = runBlocking {
        db.useReaderConnection { c ->
            c.usePrepared(sql) {
                it.step()
                it.getLong(0)
            }
        }
    }

    @Test fun fillsEightWeeks() {
        val db = db()
        val added = assertIs<SampleDataResult.Added>(seed(db))
        assertTrue(added.entries >= 20, "entries ${added.entries}")
        assertTrue(added.checkIns >= 56, "check-ins ${added.checkIns}")
        assertTrue(added.people >= 6, "people ${added.people}")
        assertTrue(added.photos >= 12, "photos ${added.photos}")
        val rows = entries(db)
        assertEquals(added.entries + added.checkIns, rows.size)
        val dates = rows.map { LocalDate.parse(it.localDate) }
        assertEquals(today.minus(DatePeriod(days = 55)), dates.min())
        assertEquals(today, dates.max())
        for (r in rows) {
            assertEquals(Instant.fromEpochMilliseconds(r.occurredAt).toLocalDateTime(zone).date.toString(), r.localDate)
            assertTrue(r.occurredAt <= now.toEpochMilliseconds(), "future row at ${r.occurredAt}")
        }
    }

    /** A longer journal (`--ei sample_days`, for Insights' speed) keeps photos to the last 8 weeks. */
    @Test fun aLongerJournalKeepsPhotosToTheLastEightWeeks() {
        val db = db()
        val added =
            assertIs<SampleDataResult.Added>(
                runBlocking {
                    seedSampleData(db, InMemoryPhotoStore(), now, zone, image = { byteArrayOf(it.toByte(), 1, 2) }, days = 200)
                },
            )
        assertEquals(today.minus(DatePeriod(days = 199)), entries(db).minOf { LocalDate.parse(it.localDate) })
        assertTrue(added.photos >= 12, "photos ${added.photos}")
        val oldest = today.minus(DatePeriod(days = 55)).toString()
        assertEquals(0L, count(db, "SELECT COUNT(*) FROM entry_photos p JOIN entries e ON e.id = p.entry_id WHERE e.local_date < '$oldest'"))
    }

    @Test fun backdatesCheckIns() {
        val db = db()
        seed(db)
        val days = count(
            db,
            "SELECT COUNT(DISTINCT e.local_date) FROM entries e JOIN tracker_events ev ON ev.entry_id = e.id WHERE ev.source = 'tap'",
        )
        assertTrue(days >= 40, "check-in days $days")
    }

    @Test fun mentionsAreNotContact() {
        val db = db()
        seed(db)
        val mentionedOnly = count(
            db,
            "SELECT COUNT(*) FROM entries e WHERE e.text LIKE '%@%' " +
                "AND EXISTS (SELECT 1 FROM entry_mentions m WHERE m.entry_id = e.id) " +
                "AND NOT EXISTS (SELECT 1 FROM entry_contacts c WHERE c.entry_id = e.id)",
        )
        assertTrue(mentionedOnly > 0)
        assertTrue(count(db, "SELECT COUNT(*) FROM entry_contacts") > 0)
    }

    @Test fun sameSeedSameJournal() {
        val a = db().also { seed(it) }
        val b = db().also { seed(it) }
        assertEquals(entries(a).map { it.copy(id = 0) }, entries(b).map { it.copy(id = 0) })
    }

    @Test fun refusesWhenNotEmpty() {
        val db = db()
        runBlocking {
            JournalRepository(db, FixedAppClock(now, zone), InMemoryPhotoStore())
                .saveEntry(null, EntryDraft("", Mood(0.5, null)))
        }
        assertIs<SampleDataResult.Refused>(seed(db))
        assertEquals(1, entries(db).size)
    }

    /** Refuses the first image the seeder offers (its bytes start with 0). */
    private class RefuseFirst(private val inner: InMemoryPhotoStore = InMemoryPhotoStore()) : PhotoStore by inner {
        override suspend fun add(bytes: ByteArray): DataResult<com.lattice.core.data.photos.StoredPhoto> =
            if (bytes[0] == 0.toByte()) DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD)) else inner.add(bytes)
    }

    @Test fun aRefusedPhotoIsSkipped() {
        val full = assertIs<SampleDataResult.Added>(seed(db()))
        val db = db()
        val partial = assertIs<SampleDataResult.Added>(seed(db, RefuseFirst()))
        assertEquals(full.photos - 1, partial.photos)
        assertEquals(full.entries, partial.entries)
        assertEquals(partial.photos.toLong(), count(db, "SELECT COUNT(*) FROM entry_photos"))
    }

    @Test fun memoryIsFilled() {
        val db = db()
        seed(db)
        val soon = (3..5).map { today.plusDays(it) }
        val dates = runBlocking {
            db.useReaderConnection { c ->
                c.usePrepared("SELECT month, day FROM person_dates") { s -> buildList { while (s.step()) add(s.getLong(0).toInt() to s.getLong(1).toInt()) } }
            }
        }
        assertTrue(dates.any { (m, d) -> soon.any { it.month.ordinal + 1 == m && it.day == d } }, "no date 3-5 days ahead: $dates")
        assertTrue(count(db, "SELECT COUNT(DISTINCT status) FROM gifts") >= 2)
        assertTrue(count(db, "SELECT COUNT(*) FROM person_links") >= 1)
        assertEquals(2, count(db, "SELECT COUNT(*) FROM stay_in_touch"))
        assertTrue(count(db, "SELECT COUNT(*) FROM relationship_labels WHERE builtin_key IS NULL") >= 1)
        assertTrue(count(db, "SELECT COUNT(*) FROM person_details") >= 6)
    }

    @Test fun anExistingClimbingLabelIsReused() {
        val db = db()
        runBlocking { RelationshipRepository(db).addLabel("climbing") }
        assertIs<SampleDataResult.Added>(seed(db))
        assertEquals(1, count(db, "SELECT COUNT(*) FROM relationship_labels WHERE name = 'climbing' COLLATE NOCASE"))
        assertTrue(count(db, "SELECT COUNT(*) FROM person_labels pl JOIN relationship_labels l ON l.id = pl.label_id WHERE l.name = 'climbing'") >= 1)
    }

    @Test fun aRunFourDaysBeforeALeapDayFinishes() {
        val leapEve = Instant.parse("2028-02-25T18:00:00Z")
        val result = runBlocking { seedSampleData(db(), InMemoryPhotoStore(), leapEve, zone, image = { byteArrayOf(it.toByte(), 1, 2) }) }
        assertIs<SampleDataResult.Added>(result)
    }

    /** Holds the first photo until [gate] opens, so the test can cancel the seed mid-run. */
    private class Gated(val gate: CompletableDeferred<Unit>, val started: CompletableDeferred<Unit>) : PhotoStore by InMemoryPhotoStore() {
        private val inner = InMemoryPhotoStore()
        override suspend fun add(bytes: ByteArray): DataResult<com.lattice.core.data.photos.StoredPhoto> {
            started.complete(Unit)
            gate.await()
            return inner.add(bytes)
        }
    }

    @Test fun aCancelledSeedStillFinishes() {
        val full = assertIs<SampleDataResult.Added>(seed(db()))
        val db = db()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        runBlocking {
            val job = launch(Dispatchers.Default) { seedSampleData(db, Gated(gate, started), now, zone, image = { byteArrayOf(it.toByte(), 1, 2) }) }
            started.await()
            job.cancel()
            gate.complete(Unit)
            job.join()
        }
        assertEquals((full.entries + full.checkIns), entries(db).size)
    }

    private fun LocalDate.plusDays(n: Int): LocalDate = this.minus(DatePeriod(days = -n))
}
