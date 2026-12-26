package com.lattice.reminders

import com.lattice.core.data.reminders.DigestDecision
import com.lattice.core.data.reminders.DigestRules
import com.lattice.core.data.reminders.confirmSameDay
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime

/** Attempts before a run that cannot read the database gives up for the day. */
internal const val REMINDER_MAX_ATTEMPTS = 3

/** One daily reminder's own part: [DailyReminderRun] decides when each is asked. [T] is what its notification needs. */
internal interface DailyReminder<T> {
    suspend fun isEnabled(): Boolean

    /** Its time, as a minute of the day. */
    suspend fun minute(): Int

    /** Reads what [decide] and [post] need. A failure is tried again, up to [REMINDER_MAX_ATTEMPTS] times. */
    suspend fun read(today: LocalDate): T

    suspend fun decide(today: LocalDate, content: T): DigestDecision

    /** Shows the notification; false if notifications are off. */
    suspend fun post(content: T): Boolean

    /** Runs [block], the last check of the day and [post], under the lock this notification needs, if any. */
    suspend fun whilePosting(block: suspend () -> Unit) = block()

    /** Notes that [day] is dealt with. */
    suspend fun record(day: LocalDate)

    /** Queues the next run after this one. */
    suspend fun queueNext()
}

/**
 * One run of a daily reminder: the order of steps that keeps it to **one alert a day at most**, and
 * the daily chain going. One object per run.
 *
 * Every run that reaches a decision, Send or any Skip (PAUSED included), records the day before it
 * posts, so a cancelled or killed run cannot alert twice: one missed alert beats two. Without that,
 * [DigestRules.nextRun] would also return zero again and the work would spin. Then it queues the
 * next run.
 */
internal class DailyReminderRun<T>(
    private val reminder: DailyReminder<T>,
    private val clock: AppClock,
    private val log: (message: String, error: Throwable?) -> Unit,
) {
    enum class Outcome { DONE, RETRY }

    /** The day this run decided for (read at its start); recovery records it, not a later day. */
    private var decidedOn: LocalDate? = null

    /** True when this run woke before today's slot: recovery then records no day. */
    private var beforeSlot = false

    /** [attempt] counts from zero; [forced] runs even before today's slot (debug only). */
    suspend fun run(attempt: Int, forced: Boolean = false): Outcome = try {
        steps(attempt, forced)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Never end the daily chain on an unexpected failure (a DataStore or enqueue error).
        log("run failed: ${e::class.simpleName}", null)
        recover()
    }

    /**
     * Records the day (so the next run is not due at once) and queues the next run. If either
     * fails, [Outcome.RETRY] (WorkManager backoff): a retry after the day was recorded sees
     * ALREADY_SENT, alerts nothing and queues the next run, so the daily chain never ends.
     */
    private suspend fun recover(): Outcome = try {
        if (!beforeSlot) reminder.record(decidedOn ?: clock.today())
        reminder.queueNext()
        Outcome.DONE
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("recovery failed: ${e::class.simpleName}", null)
        Outcome.RETRY
    }

    private suspend fun steps(attempt: Int, forced: Boolean): Outcome {
        if (!reminder.isEnabled()) return Outcome.DONE
        // One clock reading for the slot check and the day decided on, taken after the setting read,
        // so a run straddling midnight cannot check one day's slot and record the next day.
        val minute = reminder.minute()
        val now = clock.now()
        val zone = clock.timeZone()
        // Woken before today's slot: Doze held yesterday's run past midnight (or the wake was
        // early). Deciding now would record today and today's slot would never fire, so wait for it.
        if (!forced && !DigestRules.slotReached(now, zone, minute)) {
            beforeSlot = true
            log("woke before today's slot; waiting for it", null)
            reminder.queueNext()
            return Outcome.DONE
        }
        val today = now.toLocalDateTime(zone).date
        decidedOn = today

        val content = try {
            reminder.read(today)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("reading failed (attempt ${attempt + 1})", e)
            if (attempt + 1 < REMINDER_MAX_ATTEMPTS) return Outcome.RETRY
            // Give up for today.
            return finish(today)
        }

        val decided = reminder.decide(today, content)
        // Record before posting: if this run is cancelled or the process dies in between, the
        // replacement run sees today as done.
        reminder.record(today)
        reminder.whilePosting {
            // Checked right before posting: the work above, the write and the wait for a lock can all
            // cross midnight, and then yesterday's reminder is not posted (yesterday is recorded; the
            // next run decides the new day on its own).
            val decision = confirmSameDay(decided, decidedOn = today, today = clock.today())
            if (decision == DigestDecision.Send && !reminder.post(content)) log("not posted: notifications are off", null)
            if (decision is DigestDecision.Skip) log("skipped: ${decision.reason}", null)
        }
        return finish(today)
    }

    private suspend fun finish(today: LocalDate): Outcome {
        reminder.record(today)
        reminder.queueNext()
        return Outcome.DONE
    }
}
