package com.lattice.reminders

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.lattice.core.data.reminders.TodayItem
import com.lattice.core.data.reminders.decideDigest
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.getOrThrow
import com.lattice.features.people.today.digestLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate

private const val TAG = "DigestWorker"

/** The daily digest (unique work [ReminderScheduler.DIGEST_WORK]): one [DailyReminderRun] of [DigestReminder]. */
class DigestWorker(
    context: Context,
    params: WorkerParameters,
    private val settings: ReminderStore,
    private val reminders: ReminderRepository,
    private val scheduler: ReminderScheduler,
    private val clock: AppClock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result =
        DailyReminderRun(DigestReminder(applicationContext, settings, reminders, scheduler), clock, reminderLog(TAG))
            .run(attempt = runAttemptCount, forced = inputData.getBoolean(KEY_RUN_NOW, false))
            .toResult()

    companion object {
        /** Input flag (debug `digest_now` only): run now even before today's slot. */
        const val KEY_RUN_NOW = "run_now"
    }
}

internal fun reminderLog(tag: String): (String, Throwable?) -> Unit = { message, error -> Log.w(tag, message, error) }

internal fun DailyReminderRun.Outcome.toResult(): ListenableWorker.Result = when (this) {
    DailyReminderRun.Outcome.DONE -> ListenableWorker.Result.success()
    DailyReminderRun.Outcome.RETRY -> ListenableWorker.Result.retry()
}

/** Today's birthdays, dates and people to get in touch with, and a line for each. */
private class DigestReminder(
    private val context: Context,
    private val settings: ReminderStore,
    private val reminders: ReminderRepository,
    private val scheduler: ReminderScheduler,
) : DailyReminder<DigestReminder.Content> {
    class Content(val items: List<TodayItem>, val lines: List<String>)

    override suspend fun isEnabled() = settings.digestEnabled.first()

    override suspend fun minute() = clampMinute(settings.digestMinute.first())

    override suspend fun read(today: LocalDate): Content {
        try {
            reminders.sweepSnoozes().getOrThrow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Old snoozes only hide items that are no longer current; planning still works.
            Log.w(TAG, "snooze sweep failed", e)
        }
        // Planned at run time. What is missed when this fails comes back tomorrow: the items are windows.
        val items = reminders.planNow().getOrThrow().notify
        return Content(items, items.map { digestLine(it, today) })
    }

    override suspend fun decide(today: LocalDate, content: Content) = decideDigest(
        today = today,
        lastSentOn = settings.lastDigestOn.first(),
        pausedUntil = settings.pausedUntil.first(),
        notifyCount = content.items.size,
        permitted = ReminderNotifications.canPost(context),
    )

    override suspend fun post(content: Content) = ReminderNotifications.postDigest(context, content.items, content.lines)

    /** The lock SnoozeReceiver holds while it compares and cancels: a snooze can never dismiss a digest posted between the two. */
    override suspend fun whilePosting(block: suspend () -> Unit) = DigestNotificationLock.mutex.withLock { block() }

    override suspend fun record(day: LocalDate) = settings.recordDigestOn(day)

    override suspend fun queueNext() = scheduler.rescheduleDigest(ExistingWorkPolicy.APPEND_OR_REPLACE)
}
