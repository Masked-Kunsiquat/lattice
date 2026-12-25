package com.lattice.reminders

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.lattice.core.data.reminders.DigestRules
import com.lattice.core.data.time.AppClock
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate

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

    /**
     * Serializes every scheduling call, and the settings are read inside it: a call that read a
     * stale snapshot (app start reading "off" just before the user turns a reminder on) cannot
     * then cancel the work a newer call queued.
     */
    private val lock = Mutex()

    /** Both reminders. Throws if WorkManager cannot enqueue or cancel. */
    suspend fun reschedule(policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) = lock.withLock {
        scheduleDigest(policy)
        scheduleCheckIn(policy)
    }

    suspend fun rescheduleDigest(policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) = lock.withLock {
        scheduleDigest(policy)
    }

    suspend fun rescheduleCheckIn(policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) = lock.withLock {
        scheduleCheckIn(policy)
    }

    /** Debug only (see MainActivity): runs the digest now, as the unique work, so its own reschedule appends. */
    suspend fun runDigestNow() {
        lock.withLock {
            WorkManager.getInstance(context).enqueueUniqueWork(
                DIGEST_WORK,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequest.Builder(DigestWorker::class.java)
                    .setInputData(workDataOf(DigestWorker.KEY_RUN_NOW to true))
                    .build(),
            ).await()
        }
    }

    private suspend fun scheduleDigest(policy: ExistingWorkPolicy) = schedule(
        DIGEST_WORK,
        DigestWorker::class,
        policy,
        enabled = settings.digestEnabled.first(),
        minute = settings.digestMinute.first(),
        lastRunOn = settings.lastDigestOn.first(),
    )

    private suspend fun scheduleCheckIn(policy: ExistingWorkPolicy) = schedule(
        CHECK_IN_WORK,
        CheckInReminderWorker::class,
        policy,
        enabled = settings.checkInEnabled.first(),
        minute = settings.checkInMinute.first(),
        lastRunOn = settings.lastCheckInReminderOn.first(),
    )

    /** Awaits WorkManager's [androidx.work.Operation], so an enqueue or cancel failure throws to the caller. */
    private suspend fun schedule(
        name: String,
        worker: KClass<out ListenableWorker>,
        policy: ExistingWorkPolicy,
        enabled: Boolean,
        minute: Int,
        lastRunOn: LocalDate?,
    ) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(name).await()
            return
        }
        // The store clamps minutes already; clamp again, nextRun throws outside 0..1439.
        val delay = DigestRules.nextRun(clock.now(), clock.timeZone(), clampMinute(minute), lastRunOn)
        val request = OneTimeWorkRequest.Builder(worker.java)
            .setInitialDelay(delay.inWholeMilliseconds, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(name, policy, request).await()
    }

    companion object {
        const val DIGEST_WORK = "lattice-digest"
        const val CHECK_IN_WORK = "lattice-checkin-reminder"
    }
}
