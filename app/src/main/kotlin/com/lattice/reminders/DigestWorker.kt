package com.lattice.reminders

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import com.lattice.core.data.reminders.DigestDecision
import com.lattice.core.data.reminders.DigestRules
import com.lattice.core.data.reminders.confirmSameDay
import com.lattice.core.data.reminders.decideDigest
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.getOrThrow
import com.lattice.features.people.today.digestLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime

private const val TAG = "DigestWorker"

/** Attempts before a run that cannot read the database gives up for the day. */
internal const val REMINDER_MAX_ATTEMPTS = 3

/**
 * The daily digest (unique work [ReminderScheduler.DIGEST_WORK]). Stops if the digest is off.
 * Otherwise sweeps old snoozes, plans today ([ReminderRepository.planNow], at run time), decides
 * with [decideDigest] and posts on Send.
 *
 * At most once a day: every run that reaches a decision, Send or any Skip (PAUSED included),
 * records `lastDigestOn = today` before it posts (so a cancelled or killed run cannot alert twice). Without that, [com.lattice.core.data.reminders.DigestRules.nextRun]
 * would return zero again and the work would spin. Then it queues the next run.
 */
class DigestWorker(
    context: Context,
    params: WorkerParameters,
    private val settings: ReminderStore,
    private val reminders: ReminderRepository,
    private val scheduler: ReminderScheduler,
    private val clock: AppClock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        run()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Never end the daily chain on an unexpected failure (a DataStore or enqueue error).
        Log.w(TAG, "digest run failed: ${e::class.simpleName}")
        recover()
    }

    /** The day this run decided for (read at its start); recovery records it, not a later day. */
    private var decidedOn: LocalDate? = null

    /** True when this run woke before today's slot: recovery then records no day. */
    private var beforeSlot = false

    /**
     * Records the day (so the next run is not due at once) and queues the next run. If either
     * fails, [Result.retry] (WorkManager backoff): a retry after the day was recorded sees
     * ALREADY_SENT, alerts nothing and queues the next run, so the daily chain never ends.
     */
    private suspend fun recover(): Result = try {
        if (!beforeSlot) settings.recordDigestOn(decidedOn ?: clock.today())
        scheduler.rescheduleDigest(ExistingWorkPolicy.APPEND_OR_REPLACE)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "digest recovery failed: ${e::class.simpleName}")
        Result.retry()
    }

    private suspend fun run(): Result {
        if (!settings.digestEnabled.first()) return Result.success()
        // Woken before today's slot: Doze held yesterday's run past midnight (or the wake was
        // early). Deciding now would record today and today's slot would never fire, so wait for it.
        val forced = inputData.getBoolean(KEY_RUN_NOW, false)
        // One clock reading for the slot check and the day decided on, taken after the setting read,
        // so a run straddling midnight cannot check one day's slot and record the next day.
        val minute = clampMinute(settings.digestMinute.first())
        val now = clock.now()
        val zone = clock.timeZone()
        if (!forced && !DigestRules.slotReached(now, zone, minute)) {
            beforeSlot = true
            Log.i(TAG, "woke before today's slot; waiting for it")
            scheduler.rescheduleDigest(ExistingWorkPolicy.APPEND_OR_REPLACE)
            return Result.success()
        }
        val today = now.toLocalDateTime(zone).date
        decidedOn = today

        try {
            reminders.sweepSnoozes().getOrThrow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Old snoozes only hide items that are no longer current; planning still works.
            Log.w(TAG, "snooze sweep failed", e)
        }

        val (plan, lines) = try {
            val plan = reminders.planNow().getOrThrow()
            plan to plan.notify.map { digestLine(it, today) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "planning failed (attempt ${runAttemptCount + 1})", e)
            if (runAttemptCount + 1 < REMINDER_MAX_ATTEMPTS) return Result.retry()
            // Give up for today; the items are windows, so they come back tomorrow.
            return finish(today)
        }

        val decided = decideDigest(
            today = today,
            lastSentOn = settings.lastDigestOn.first(),
            pausedUntil = settings.pausedUntil.first(),
            notifyCount = plan.notify.size,
            permitted = ReminderNotifications.canPost(applicationContext),
        )
        // Record before posting: if this run is cancelled or the process dies in between, the
        // replacement run sees today as done. One missed alert beats two.
        settings.recordDigestOn(today)
        // Under the lock SnoozeReceiver holds while it compares and cancels, so a snooze can never
        // dismiss a digest posted between its check and its cancel. The day is checked inside the
        // lock, right before posting: the work above, the write and the wait for the lock can all
        // cross midnight, and then yesterday's digest is not posted (yesterday is recorded; the
        // next run decides the new day on its own).
        val decision = DigestNotificationLock.mutex.withLock {
            val now = confirmSameDay(decided, decidedOn = today, today = clock.today())
            if (now == DigestDecision.Send && !ReminderNotifications.postDigest(applicationContext, plan.notify, lines)) {
                Log.w(TAG, "digest not posted: notifications are off")
            }
            now
        }
        if (decision is DigestDecision.Skip) Log.i(TAG, "digest skipped: ${decision.reason}")
        return finish(today)
    }

    private suspend fun finish(today: LocalDate): Result {
        settings.recordDigestOn(today)
        scheduler.rescheduleDigest(ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        /** Input flag (debug `digest_now` only): run now even before today's slot. */
        const val KEY_RUN_NOW = "run_now"
    }
}
