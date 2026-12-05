package com.lattice.reminders

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import com.lattice.core.data.reminders.DigestRules
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass

/**
 * Queues each enabled reminder as unique one-time work at its next slot
 * ([DigestRules.nextRun] from [AppClock]), and cancels a disabled one. Each run reschedules the next.
 *
 * [reschedule]'s policy depends on the caller:
 * - REPLACE (default): a setting changed, or the clock or zone did (TimeChangeReceiver).
 * - KEEP: app start, which also happens when the process starts just to run a worker; REPLACE
 *   there would cancel that worker.
 * - APPEND_OR_REPLACE: from inside a worker, for its own work only (it is itself that unique work).
 *   REPLACE would cancel the running worker; appending queues the next run once this one succeeds
 *   (WorkManager starts the initial delay when the dependent is unblocked, i.e. right then).
 */
class ReminderScheduler(
    context: Context,
    private val settings: ReminderStore,
    private val clock: AppClock,
) {
    private val context = context.applicationContext

    /** Both reminders. */
    suspend fun reschedule(policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
        rescheduleDigest(policy)
        rescheduleCheckIn(policy)
    }

    suspend fun rescheduleDigest(policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) = schedule(
        DIGEST_WORK, DigestWorker::class, policy,
        enabled = settings.digestEnabled.first(),
        minute = settings.digestMinute.first(),
        lastRunOn = settings.lastDigestOn.first(),
    )

    suspend fun rescheduleCheckIn(policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) = schedule(
        CHECK_IN_WORK, CheckInReminderWorker::class, policy,
        enabled = settings.checkInEnabled.first(),
        minute = settings.checkInMinute.first(),
        lastRunOn = settings.lastCheckInReminderOn.first(),
    )

    /** Debug only (see MainActivity): runs the digest now, as the unique work, so its own reschedule appends. */
    fun runDigestNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            DIGEST_WORK, ExistingWorkPolicy.REPLACE, OneTimeWorkRequest.Builder(DigestWorker::class.java).build(),
        )
    }

    private fun schedule(
        name: String,
        worker: KClass<out ListenableWorker>,
        policy: ExistingWorkPolicy,
        enabled: Boolean,
        minute: Int,
        lastRunOn: LocalDate?,
    ) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(name)
            return
        }
        // The store clamps minutes already; clamp again, nextRun throws outside 0..1439.
        val delay = DigestRules.nextRun(clock.now(), clock.timeZone(), clampMinute(minute), lastRunOn)
        val request = OneTimeWorkRequest.Builder(worker.java)
            .setInitialDelay(delay.inWholeMilliseconds, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(name, policy, request)
    }

    companion object {
        const val DIGEST_WORK = "lattice-digest"
        const val CHECK_IN_WORK = "lattice-checkin-reminder"
    }
}
