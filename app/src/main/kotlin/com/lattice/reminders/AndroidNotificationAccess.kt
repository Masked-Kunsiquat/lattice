package com.lattice.reminders

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.lattice.features.settings.NotificationAccess

/**
 * POST_NOTIFICATIONS (API 33+) and the system-wide switch, for the Reminders page. Construct it in
 * the activity's `onCreate` (the launcher must be registered before the activity starts).
 */
class AndroidNotificationAccess(private val activity: ComponentActivity) : NotificationAccess {
    private var pending: ((Boolean) -> Unit)? = null

    private val launcher: ActivityResultLauncher<String> =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            val callback = pending
            pending = null
            callback?.invoke(isGranted())
        }

    override fun isGranted(): Boolean {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permitted && NotificationManagerCompat.from(activity).areNotificationsEnabled()
    }

    override fun request(onResult: (Boolean) -> Unit) {
        if (isGranted()) {
            onResult(true)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pending = onResult
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            // Below API 33 the only way off is the system switch, which the user must flip.
            onResult(false)
        }
    }

    override fun openSystemSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity.startActivity(intent)
    }
}
