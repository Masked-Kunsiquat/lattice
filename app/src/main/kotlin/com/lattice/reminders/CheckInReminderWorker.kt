package com.lattice.reminders

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import com.lattice.core.data.util.getOrThrow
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
        val today = clock.today()
        if (runCatching { settings.recordCheckInReminderOn(today) }.isSuccess) {
            runCatching { scheduler.rescheduleCheckIn(ExistingWorkPolicy.APPEND_OR_REPLACE) }
        }
        Result.success()
    }

    private suspend fun run(): Result {
        if (!settings.checkInEnabled.first()) return Result.success()
        val today = clock.today()

        val entries = try {
            reminders.entriesToday().getOrThrow()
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
        // Record before posting so a cancelled or killed run cannot alert twice.
        settings.recordCheckInReminderOn(today)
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
