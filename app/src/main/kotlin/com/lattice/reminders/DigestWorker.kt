package com.lattice.reminders

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import com.lattice.core.data.reminders.DigestDecision
import com.lattice.core.data.reminders.decideDigest
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

private const val TAG = "DigestWorker"

/** Attempts before a run that cannot read the database gives up for the day. */
internal const val REMINDER_MAX_ATTEMPTS = 3

/**
 * The daily digest (unique work [ReminderScheduler.DIGEST_WORK]). Stops if the digest is off.
 * Otherwise sweeps old snoozes, plans today ([ReminderRepository.planNow], at run time), decides
 * with [decideDigest] and posts on Send.
 *
 * At most once a day: every run that reaches a decision, Send or any Skip (PAUSED included),
 * records `lastDigestOn = today`. Without that, [com.lattice.core.data.reminders.DigestRules.nextRun]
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

    override suspend fun doWork(): Result {
        if (!settings.digestEnabled.first()) return Result.success()
        val today = clock.today()

        try {
            reminders.sweepSnoozes()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Old snoozes only hide items that are no longer current; planning still works.
            Log.w(TAG, "snooze sweep failed", e)
        }

        val plan = try {
            reminders.planNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "planning failed (attempt ${runAttemptCount + 1})", e)
            if (runAttemptCount + 1 < REMINDER_MAX_ATTEMPTS) return Result.retry()
            // Give up for today; the items are windows, so they come back tomorrow.
            return finish(today)
        }

        val decision = decideDigest(
            today = today,
            lastSentOn = settings.lastDigestOn.first(),
            pausedUntil = settings.pausedUntil.first(),
            notifyCount = plan.notify.size,
            permitted = ReminderNotifications.canPost(applicationContext),
        )
        if (decision == DigestDecision.Send && !ReminderNotifications.postDigest(applicationContext, plan.notify)) {
            Log.w(TAG, "digest not posted: notifications are off")
        }
        if (decision is DigestDecision.Skip) Log.i(TAG, "digest skipped: ${decision.reason}")
        return finish(today)
    }

    private suspend fun finish(today: LocalDate): Result {
        settings.recordDigestOn(today)
        scheduler.rescheduleDigest(ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }
}
