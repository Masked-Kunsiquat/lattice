package com.lattice.reminders

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.lattice.ACTION_CHECK_IN
import com.lattice.ACTION_OPEN_TODAY
import com.lattice.MainActivity
import com.lattice.R
import com.lattice.core.data.reminders.TodayItem
import kotlinx.coroutines.sync.Mutex

const val DIGEST_NOTIFICATION_ID = 1001

/**
 * One critical section, process-wide, for posting the digest ([DigestWorker]) and for
 * [SnoozeReceiver]'s read-compare-cancel of it: both run in the app process. Without it a digest
 * posted between the receiver's check and its cancel (same id) would be dismissed unseen.
 */
internal object DigestNotificationLock {
    val mutex = Mutex()
}
const val CHECK_IN_NOTIFICATION_ID = 1002

/** The digest notification's extra: the Today item keys it shows. */
internal const val EXTRA_DIGEST_KEYS = "com.lattice.digest_keys"

const val REMINDERS_CHANNEL_ID = "reminders"
const val CHECK_IN_CHANNEL_ID = "check_in"

private const val TAG = "ReminderNotifications"

// PendingIntent request codes: fixed per purpose (never time-derived), so each one replaces itself.
private const val REQUEST_OPEN_TODAY = 1001
private const val REQUEST_OPEN_CHECK_IN = 1002
private const val REQUEST_SNOOZE_TOMORROW = 2001
private const val REQUEST_SNOOZE_WEEK = 2002
private const val REQUEST_SNOOZE_ALL = 2003

/** The two channels and the two notifications. */
object ReminderNotifications {

    /** Idempotent: creating an existing channel only updates its name. */
    fun ensureChannels(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(REMINDERS_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(R.string.channel_reminders))
                    .build(),
                NotificationChannelCompat.Builder(CHECK_IN_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(R.string.channel_check_in))
                    .build(),
            ),
        )
    }

    /** The system switch, plus POST_NOTIFICATIONS on API 33+. */
    fun canPost(context: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Posts the digest for [notify] (not empty), one of [lines] each. Returns false when posting is not permitted. */
    fun postDigest(context: Context, notify: List<TodayItem>, lines: List<String>): Boolean {
        val style = NotificationCompat.InboxStyle()
        lines.forEach(style::addLine)
        val builder = NotificationCompat.Builder(context, REMINDERS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(lines.singleOrNull() ?: count(context, lines.size))
            .setContentText(lines.joinToString(" · "))
            .setStyle(style)
            .setContentIntent(openActivity(context, ACTION_OPEN_TODAY, REQUEST_OPEN_TODAY))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            // Names, details and gift ideas stay off the lock screen: it shows a generic version.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicDigest(context, notify.size))
            // Which items this digest shows: a snooze action cancels the digest only if it is still this one.
            .addExtras(Bundle().apply { putStringArray(EXTRA_DIGEST_KEYS, notify.map { it.key }.toTypedArray()) })
        // Android shows at most three actions: per-item buttons only fit a single item.
        val single = notify.singleOrNull()
        if (single != null) {
            builder.addAction(0, context.getString(R.string.snooze_tomorrow), snooze(context, listOf(single.key), 1, REQUEST_SNOOZE_TOMORROW))
            builder.addAction(0, context.getString(R.string.snooze_week), snooze(context, listOf(single.key), 7, REQUEST_SNOOZE_WEEK))
        } else {
            builder.addAction(0, context.getString(R.string.snooze_all_tomorrow), snooze(context, notify.map { it.key }, 1, REQUEST_SNOOZE_ALL))
        }
        return post(context, DIGEST_NOTIFICATION_ID, builder)
    }

    /** The lock-screen version of the digest: no names or details, only a count. */
    private fun publicDigest(context: Context, count: Int): android.app.Notification =
        NotificationCompat.Builder(context, REMINDERS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(count(context, count))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()

    private fun count(context: Context, count: Int): String = context.resources.getQuantityString(R.plurals.reminders_count, count, count)

    /** Posts the check-in reminder. Returns false when posting is not permitted. */
    fun postCheckIn(context: Context): Boolean {
        val builder = NotificationCompat.Builder(context, CHECK_IN_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.check_in_reminder_title))
            .setContentText(context.getString(R.string.check_in_reminder_text))
            .setContentIntent(openActivity(context, ACTION_CHECK_IN, REQUEST_OPEN_CHECK_IN))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
        return post(context, CHECK_IN_NOTIFICATION_ID, builder)
    }

    private fun post(context: Context, id: Int, builder: NotificationCompat.Builder): Boolean {
        ensureChannels(context)
        // Checked right here (not only by the caller), so posting never happens without permission.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        return try {
            manager.notify(id, builder.build())
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "notification refused", e)
            false
        }
    }

    private fun openActivity(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /**
     * CANCEL_CURRENT, not UPDATE_CURRENT: the request code is fixed and the intents differ only in
     * extras, so updating would hand an older, still visible digest's button this digest's keys.
     * Cancelling makes the older button's token dead instead (a tap does nothing).
     */
    private fun snooze(context: Context, keys: List<String>, days: Int, requestCode: Int): PendingIntent {
        val intent = Intent(context, SnoozeReceiver::class.java).putExtras(snoozeIntentExtras(keys, days))
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT,
        )
    }
}
