package com.lattice.reminders

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import com.lattice.core.data.reminders.DigestDecision
import com.lattice.core.data.reminders.DigestRules
import com.lattice.core.data.reminders.confirmSameDay
import com.lattice.core.data.reminders.decideCheckInReminder
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.getOrThrow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime

private const val TAG = "CheckInReminderWorker"

/**
 * The daily check-in reminder (unique work [ReminderScheduler.CHECK_IN_WORK]). The same shape as
 * [DigestWorker]: stops if off; otherwise counts today's entries, decides with
 * [decideCheckInReminder], records `lastCheckInReminderOn = today` on every decided
 * run (any Skip included) before posting on Send, and queues the next run. Tapping it opens the check-in.
 */
class CheckInReminderWorker(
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
        Log.w(TAG, "check-in reminder run failed: ${e::class.simpleName}")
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
        if (!beforeSlot) settings.recordCheckInReminderOn(decidedOn ?: clock.today())
        scheduler.rescheduleCheckIn(ExistingWorkPolicy.APPEND_OR_REPLACE)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "check-in reminder recovery failed: ${e::class.simpleName}")
        Result.retry()
    }

    private suspend fun run(): Result {
        if (!settings.checkInEnabled.first()) return Result.success()
        // Woken before today's slot (yesterday's run held past midnight, or an early wake): wait
        // for the slot rather than decide and record today now.
        // One clock reading for the slot check and the day decided on (see DigestWorker).
        val minute = clampMinute(settings.checkInMinute.first())
        val now = clock.now()
        val zone = clock.timeZone()
        if (!DigestRules.slotReached(now, zone, minute)) {
            beforeSlot = true
            Log.i(TAG, "woke before today's slot; waiting for it")
            scheduler.rescheduleCheckIn(ExistingWorkPolicy.APPEND_OR_REPLACE)
            return Result.success()
        }
        val today = now.toLocalDateTime(zone).date
        decidedOn = today

        val entries = try {
            reminders.entriesToday().getOrThrow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "counting today's entries failed (attempt ${runAttemptCount + 1})", e)
            if (runAttemptCount + 1 < REMINDER_MAX_ATTEMPTS) return Result.retry()
            return finish(today)
        }

        val decided = decideCheckInReminder(
            today = today,
            lastSentOn = settings.lastCheckInReminderOn.first(),
            entriesToday = entries,
            permitted = ReminderNotifications.canPost(applicationContext),
        )
        // Record before posting so a cancelled or killed run cannot alert twice.
        settings.recordCheckInReminderOn(today)
        // The work above (the bookkeeping write included) can cross midnight: then do not post for
        // yesterday; yesterday is recorded and the next run decides the new day on its own.
        val decision = confirmSameDay(decided, decidedOn = today, today = clock.today())
        if (decision == DigestDecision.Send && !ReminderNotifications.postCheckIn(applicationContext)) {
            Log.w(TAG, "check-in reminder not posted: notifications are off")
        }
        if (decision is DigestDecision.Skip) Log.i(TAG, "check-in reminder skipped: ${decision.reason}")
        return finish(today)
    }

    private suspend fun finish(today: LocalDate): Result {
        settings.recordCheckInReminderOn(today)
        scheduler.rescheduleCheckIn(ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }
}
