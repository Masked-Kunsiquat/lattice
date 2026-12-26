package com.lattice.core.data.repository

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.inMemoryTestDb
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import kotlin.test.fail
import kotlin.time.Instant
import kotlinx.coroutines.flow.first

/** Noon UTC on 2026-12-04. */
val NOON: Instant = Instant.parse("2026-12-04T12:00:00Z")

/** Unwraps a [DataResult.Success] or fails the test. */
fun <T> ok(result: DataResult<T>): T = when (result) {
    is DataResult.Success -> result.data
    else -> fail("expected Success, got $result")
}

/** A fresh in-memory database with all three repositories on a [FixedAppClock] at [NOON]. */
class RepoFixture(val clock: FixedAppClock = FixedAppClock(NOON)) {
    val db: LatticeDatabase = inMemoryTestDb()
    val journal = JournalRepository(db, clock, InMemoryPhotoStore())
    val people = PeopleRepository(db, journal, clock)
    val trackers = TrackerRepository(db)
    val memory = PersonMemoryRepository(db, clock)
    val relationships = RelationshipRepository(db)
    val reminders = ReminderRepository(db, clock)

    suspend fun trackerId(tag: String): Long = trackers.all().first().single { it.tag == tag }.id

    /** The ids of [tags], creating the missing ones as saving a text that holds them does. */
    suspend fun ensureTags(vararg tags: String, valued: Set<String> = emptySet()): Map<String, Long> =
        db.writeTransaction { ensureTrackerTags(db.trackerDao(), tags.toList(), valued) }

    fun close() = db.close()
}
