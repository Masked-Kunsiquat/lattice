package com.lattice.reminders

import com.lattice.core.data.reminders.DigestDecision
import com.lattice.core.data.reminders.SkipReason
import com.lattice.core.data.time.AppClock
import com.lattice.reminders.DailyReminderRun.Outcome
import java.io.IOException
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Both daily reminders run through this: never two alerts for a day, and always a next run. */
class DailyReminderRunTest {
    private val clock = object : AppClock {
        var at = Instant.parse("2026-12-26T09:00:00Z")
        override fun now() = at
        override fun timeZone() = TimeZone.UTC
    }
    private val today = LocalDate(2026, 12, 26)
    private val steps = mutableListOf<String>()

    /** Remembers the day it recorded, as the settings do, and notes each step. */
    private inner class Fake(
        var enabled: Boolean = true,
        var read: () -> Unit = {},
        var onRecord: () -> Unit = {},
        var onPost: () -> Unit = {},
        var onQueue: () -> Unit = {},
        var onLock: () -> Unit = {},
        var skip: SkipReason? = null,
    ) : DailyReminder<String> {
        var recorded: LocalDate? = null

        override suspend fun isEnabled() = enabled
        override suspend fun minute() = 8 * 60
        override suspend fun read(today: LocalDate): String {
            read()
            return "content"
        }
        override suspend fun decide(today: LocalDate, content: String): DigestDecision = when {
            recorded == today -> DigestDecision.Skip(SkipReason.ALREADY_SENT)
            else -> skip?.let { DigestDecision.Skip(it) } ?: DigestDecision.Send
        }
        override suspend fun post(content: String): Boolean {
            steps += "post"
            onPost()
            return true
        }
        override suspend fun whilePosting(block: suspend () -> Unit) {
            onLock()
            block()
        }
        override suspend fun record(day: LocalDate) {
            onRecord()
            recorded = day
            steps += "record $day"
        }
        override suspend fun queueNext() {
            onQueue()
            steps += "queue"
        }
    }

    private fun run(reminder: Fake, attempt: Int = 0, forced: Boolean = false): Outcome =
        runBlocking { DailyReminderRun(reminder, clock) { _, _ -> }.run(attempt, forced) }

    private fun posts() = steps.count { it == "post" }

    @Test fun theDayIsRecordedBeforeTheAlert() {
        assertEquals(Outcome.DONE, run(Fake()))
        assertEquals(listOf("record $today", "post", "record $today", "queue"), steps)
    }

    @Test fun aRunKilledWhilePostingNeverAlertsAgain() {
        val reminder = Fake(onPost = { throw CancellationException("stopped") })
        assertThrows(CancellationException::class.java) { run(reminder) }
        reminder.onPost = {}
        assertEquals(Outcome.DONE, run(reminder))
        assertEquals(1, posts())
        assertEquals("queue", steps.last())
    }

    @Test fun aDayThatCantBeRecordedIsNotAlerted() {
        val reminder = Fake(onRecord = { throw IOException("disk full") })
        assertEquals(Outcome.RETRY, run(reminder))
        assertEquals(0, posts())
    }

    /** Else the same run would be due again at once, for ever. */
    @Test fun aSkippedDayIsRecordedToo() {
        for (reason in listOf(SkipReason.PAUSED, SkipReason.NOTHING_TO_SEND, SkipReason.NOT_PERMITTED, SkipReason.ENTRY_EXISTS)) {
            steps.clear()
            assertEquals(Outcome.DONE, run(Fake(skip = reason)))
            assertEquals(listOf("record $today", "record $today", "queue"), steps)
        }
    }

    @Test fun offDoesNothing() {
        assertEquals(Outcome.DONE, run(Fake(enabled = false)))
        assertEquals(emptyList<String>(), steps)
    }

    /** Yesterday's run, held past midnight: today's reminder must still come. */
    @Test fun wokenBeforeTodaysTimeItOnlyWaits() {
        clock.at = Instant.parse("2026-12-26T00:10:00Z")
        assertEquals(Outcome.DONE, run(Fake()))
        assertEquals(listOf("queue"), steps)
        steps.clear()
        assertEquals(Outcome.DONE, run(Fake(), forced = true))
        assertEquals(1, posts())
    }

    @Test fun aFailureBeforeTodaysTimeRecordsNoDay() {
        clock.at = Instant.parse("2026-12-26T00:10:00Z")
        var tries = 0
        assertEquals(Outcome.DONE, run(Fake(onQueue = { if (tries++ == 0) throw IOException("busy") })))
        assertEquals(listOf("queue"), steps)
    }

    @Test fun midnightWhileItWaitsToPostMeansNoAlert() {
        val reminder = Fake(onLock = { clock.at = Instant.parse("2026-12-27T00:00:01Z") })
        assertEquals(Outcome.DONE, run(reminder))
        assertEquals(0, posts())
        assertEquals(today, reminder.recorded)
        assertEquals("queue", steps.last())
    }

    @Test fun aFailedReadIsTriedAgainThenGivenUpForTheDay() {
        val reminder = Fake(read = { throw IOException("locked") })
        assertEquals(Outcome.RETRY, run(reminder, attempt = 0))
        assertEquals(Outcome.RETRY, run(reminder, attempt = 1))
        assertEquals(emptyList<String>(), steps)
        assertEquals(Outcome.DONE, run(reminder, attempt = 2))
        assertEquals(listOf("record $today", "queue"), steps)
    }

    @Test fun anUnexpectedFailureStillQueuesTheNextRun() {
        assertEquals(Outcome.DONE, run(Fake(onPost = { error("no such channel") })))
        assertEquals(listOf("record $today", "post", "record $today", "queue"), steps)
    }

    /** The next run can't be queued: WorkManager tries this one again, which queues and does not alert. */
    @Test fun aNextRunThatCantBeQueuedIsTriedAgain() {
        val reminder = Fake(onQueue = { throw IOException("busy") })
        assertEquals(Outcome.RETRY, run(reminder))
        reminder.onQueue = {}
        assertEquals(Outcome.DONE, run(reminder, attempt = 1))
        assertEquals(1, posts())
        assertEquals("queue", steps.last())
    }
}
