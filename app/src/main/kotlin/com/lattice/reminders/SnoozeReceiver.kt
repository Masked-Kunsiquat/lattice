package com.lattice.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private const val TAG = "SnoozeReceiver"

internal const val EXTRA_SNOOZE_KEYS = "keys"
internal const val EXTRA_SNOOZE_DAYS = "days"

/** One snooze action: hide [keys] (Today item keys, e.g. `date:4`) for [days] (1 or 7). */
data class SnoozeRequest(val keys: List<String>, val days: Int)

/** Pure: the extras of a snooze broadcast, as a map ([snoozeIntentExtras] wraps it in a Bundle). */
internal fun snoozeExtras(keys: List<String>, days: Int): Map<String, Any> =
    mapOf(EXTRA_SNOOZE_KEYS to keys.toTypedArray(), EXTRA_SNOOZE_DAYS to days)

fun snoozeIntentExtras(keys: List<String>, days: Int): Bundle = Bundle().apply {
    for ((name, value) in snoozeExtras(keys, days)) {
        @Suppress("UNCHECKED_CAST")
        when (value) {
            is Int -> putInt(name, value)
            is Array<*> -> putStringArray(name, value as Array<String>)
            else -> error("unexpected snooze extra $name")
        }
    }
}

/** Pure: null unless there is at least one non-blank key and [days] is 1 or 7. */
internal fun parseSnooze(keys: Array<String>?, days: Int?): SnoozeRequest? {
    val kept = keys?.filter { it.isNotBlank() }.orEmpty()
    if (kept.isEmpty() || days !in SNOOZE_DAYS) return null
    return SnoozeRequest(kept, days!!)
}

fun parseSnoozeExtras(extras: Bundle?): SnoozeRequest? = parseSnooze(
    keys = extras?.getStringArray(EXTRA_SNOOZE_KEYS),
    days = extras?.takeIf { it.containsKey(EXTRA_SNOOZE_DAYS) }?.getInt(EXTRA_SNOOZE_DAYS),
)

private val SNOOZE_DAYS = setOf(1, 7)

/**
 * The digest's snooze actions (explicit broadcasts, not exported). Snoozes each key through
 * [ReminderRepository.snooze], which ignores keys whose item is gone, then removes the digest.
 */
class SnoozeReceiver : BroadcastReceiver(), KoinComponent {
    private val reminders: ReminderRepository by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val request = parseSnoozeExtras(intent.extras) ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                for (key in request.keys) {
                    val result = reminders.snooze(key, request.days)
                    if (result is DataResult.Error) Log.w(TAG, "snooze failed", result.throwable)
                }
                NotificationManagerCompat.from(context).cancel(DIGEST_NOTIFICATION_ID)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "snooze failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
