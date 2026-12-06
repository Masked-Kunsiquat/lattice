package com.lattice.reminders

import android.app.NotificationManager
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
import kotlinx.coroutines.sync.withLock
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
 * Pure: whether a snooze action for [actionKeys] may cancel the posted digest showing [postedKeys]
 * (null when none is posted). Only its own digest: a stale action from an older digest must not
 * dismiss a newer one that shows other items.
 */
internal fun snoozeMayCancelDigest(actionKeys: List<String>, postedKeys: List<String>?): Boolean =
    postedKeys != null && postedKeys.toSet() == actionKeys.toSet()

/**
 * The digest's snooze actions (explicit broadcasts, not exported). Snoozes each key through
 * [ReminderRepository.snooze], which ignores keys whose item is gone. Then removes the digest, but
 * only if every snooze succeeded (otherwise its actions stay for a retry) and the posted digest is
 * still the one this action came from ([snoozeMayCancelDigest]).
 */
class SnoozeReceiver : BroadcastReceiver(), KoinComponent {
    private val reminders: ReminderRepository by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val request = parseSnoozeExtras(intent.extras) ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                var allSnoozed = true
                for (key in request.keys) {
                    val result = reminders.snooze(key, request.days)
                    if (result is DataResult.Error) {
                        allSnoozed = false
                        Log.w(TAG, "snooze failed: ${result.throwable::class.simpleName}")
                    }
                }
                if (allSnoozed) {
                    // Read, compare and cancel under the lock DigestWorker posts under.
                    DigestNotificationLock.mutex.withLock {
                        if (snoozeMayCancelDigest(request.keys, postedDigestKeys(context))) {
                            NotificationManagerCompat.from(context).cancel(DIGEST_NOTIFICATION_ID)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "snooze failed: ${e::class.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }

    /** The item keys of the digest currently posted, or null when none is. */
    private fun postedDigestKeys(context: Context): List<String>? {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        val posted = manager.activeNotifications.firstOrNull { it.id == DIGEST_NOTIFICATION_ID } ?: return null
        return posted.notification.extras.getStringArray(EXTRA_DIGEST_KEYS)?.toList()
    }
}
