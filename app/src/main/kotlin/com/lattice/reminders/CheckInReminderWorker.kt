package com.lattice.reminders

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import com.lattice.core.data.reminders.DigestDecision
import com.lattice.core.data.reminders.decideCheckInReminder
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

private const val TAG = "CheckInReminderWorker"

/**
 * The daily check-in reminder (unique work [ReminderScheduler.CHECK_IN_WORK]). The same shape as
 * [DigestWorker]: stops if off; otherwise counts today's entries, decides with
 * [decideCheckInReminder], posts on Send, records `lastCheckInReminderOn = today` on every decided
 * run (any Skip included) and queues the next run. Tapping it opens the check-in.
 */
class CheckInReminderWorker(
    context: Context,
    params: WorkerParameters,
    private val settings: ReminderStore,
    private val reminders: ReminderRepository,
    private val scheduler: ReminderScheduler,
    private val clock: AppClock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!settings.checkInEnabled.first()) return Result.success()
        val today = clock.today()

        val entries = try {
            reminders.entriesToday()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "counting today's entries failed (attempt ${runAttemptCount + 1})", e)
            if (runAttemptCount + 1 < REMINDER_MAX_ATTEMPTS) return Result.retry()
            return finish(today)
        }

        val decision = decideCheckInReminder(
            today = today,
            lastSentOn = settings.lastCheckInReminderOn.first(),
            entriesToday = entries,
            permitted = ReminderNotifications.canPost(applicationContext),
        )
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
