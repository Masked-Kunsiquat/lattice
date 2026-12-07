package com.lattice.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingWorkPolicy
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private const val TAG = "TimeChangeReceiver"

/**
 * The clock, the time zone or the device (boot) changed: requeue both reminders from the current
 * [com.lattice.core.data.time.AppClock], so the next slot is in the new local time. Exported (the
 * system sends these), so any other action is ignored.
 */
class TimeChangeReceiver : BroadcastReceiver(), KoinComponent {
    private val scheduler: ReminderScheduler by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // At boot the queued work survives (its delay is kept) and LatticeApp has already
                // run KEEP: REPLACE here could race an overdue run WorkManager starts at boot. A
                // time or zone change moves the slot, so that replaces.
                val policy = if (intent.action == Intent.ACTION_BOOT_COMPLETED) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE
                scheduler.reschedule(policy)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "reschedule failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val ACTIONS = setOf(Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_BOOT_COMPLETED)
    }
}
