package com.lattice.reminders

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import com.lattice.core.data.reminders.decideCheckInReminder
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.getOrThrow
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

/**
 * The daily check-in reminder (unique work [ReminderScheduler.CHECK_IN_WORK]): one [DailyReminderRun]
 * of [CheckInReminder]. Tapping it opens the check-in.
 */
class CheckInReminderWorker(
    context: Context,
    params: WorkerParameters,
    private val settings: ReminderStore,
    private val reminders: ReminderRepository,
    private val scheduler: ReminderScheduler,
    private val clock: AppClock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result =
        DailyReminderRun(CheckInReminder(applicationContext, settings, reminders, scheduler), clock, reminderLog("CheckInReminderWorker"))
            .run(attempt = runAttemptCount)
            .toResult()
}

/** Only for a day with no entry yet; what it reads is how many there are. */
private class CheckInReminder(
    private val context: Context,
    private val settings: ReminderStore,
    private val reminders: ReminderRepository,
    private val scheduler: ReminderScheduler,
) : DailyReminder<Int> {
    override suspend fun isEnabled() = settings.checkInEnabled.first()

    override suspend fun minute() = clampMinute(settings.checkInMinute.first())

    override suspend fun read(today: LocalDate): Int = reminders.entriesToday().getOrThrow()

    override suspend fun decide(today: LocalDate, content: Int) = decideCheckInReminder(
        today = today,
        lastSentOn = settings.lastCheckInReminderOn.first(),
        entriesToday = content,
        permitted = ReminderNotifications.canPost(context),
    )

    override suspend fun post(content: Int) = ReminderNotifications.postCheckIn(context)

    override suspend fun record(day: LocalDate) = settings.recordCheckInReminderOn(day)

    override suspend fun queueNext() = scheduler.rescheduleCheckIn(ExistingWorkPolicy.APPEND_OR_REPLACE)
}
