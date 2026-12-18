package com.lattice.core.ui.platform

/**
 * Notification permission, as the Reminders page and the save moment need it. [request] asks the system (a no-op that
 * reports the current state where nothing needs asking) and reports whether notifications are on.
 */
interface NotificationAccess {
    fun isGranted(): Boolean
    fun request(onResult: (Boolean) -> Unit)
    fun openSystemSettings()
}

/** Used where there is no notification permission (desktop, tests): access counts as granted. */
object AlwaysGrantedNotifications : NotificationAccess {
    override fun isGranted(): Boolean = true
    override fun request(onResult: (Boolean) -> Unit) = onResult(true)
    override fun openSystemSettings() = Unit
}
