package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** What the Reminders page shows. Minutes are minutes of the day (0..1439). */
data class RemindersUiState(
    val digestEnabled: Boolean = false,
    val digestMinute: Int = 1140,
    /** Set only while the pause is still in effect. */
    val pausedUntil: LocalDate? = null,
    val checkInEnabled: Boolean = false,
    val checkInMinute: Int = 1260,
    /** A reminder is on but the system blocks Lattice's notifications. */
    val notificationsOff: Boolean = false,
    /** One-shot: the screen should ask for notification access, then call [RemindersViewModel.requestHandled]. */
    val requestPermission: Boolean = false,
    val loaded: Boolean = false,
)

interface RemindersActions {
    fun setDigestEnabled(enabled: Boolean)
    fun setDigestMinute(minute: Int)
    fun pauseDays(days: Int)
    fun resume()
    fun setCheckInEnabled(enabled: Boolean)
    fun setCheckInMinute(minute: Int)
}

class RemindersViewModel(
    private val settings: ReminderSettings,
    private val clock: AppClock,
) : ViewModel(), RemindersActions {
    // Null until the screen first reports the system state. The ViewModel holds no platform object:
    // the screen owns the NotificationAccess (it is tied to the Activity) and reports back.
    private val granted = MutableStateFlow<Boolean?>(null)
    private val requestPermission = MutableStateFlow(false)

    val state: StateFlow<RemindersUiState> = combine(
        settings.digestEnabled,
        settings.digestMinute,
        settings.pausedUntil,
        settings.checkInEnabled,
        settings.checkInMinute,
    ) { digest, digestAt, paused, checkIn, checkInAt ->
        Five(digest, digestAt, paused, checkIn, checkInAt)
    }.combine(granted) { f, ok -> Pair(f, ok) }.combine(requestPermission) { (f, ok), ask ->
        RemindersUiState(
            digestEnabled = f.digest,
            digestMinute = f.digestAt,
            pausedUntil = f.paused?.takeIf { clock.today() < it },
            checkInEnabled = f.checkIn,
            checkInMinute = f.checkInAt,
            notificationsOff = (f.digest || f.checkIn) && ok == false,
            requestPermission = ask,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RemindersUiState())

    private data class Five(val digest: Boolean, val digestAt: Int, val paused: LocalDate?, val checkIn: Boolean, val checkInAt: Int)

    /** The system state, read by the screen (on resume, or after a request). */
    fun refreshAccess(granted: Boolean) {
        this.granted.value = granted
    }

    /** The answer to a permission request the screen made. */
    fun onAccessResult(granted: Boolean) = refreshAccess(granted)

    /** The screen has seen [RemindersUiState.requestPermission]. */
    fun requestHandled() {
        requestPermission.value = false
    }

    override fun setDigestEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setDigestEnabled(enabled) }
        if (enabled) askForAccess()
    }

    override fun setCheckInEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setCheckInEnabled(enabled) }
        if (enabled) askForAccess()
    }

    override fun setDigestMinute(minute: Int) {
        viewModelScope.launch { settings.setDigestMinute(minute.coerceIn(0, 1439)) }
    }

    override fun setCheckInMinute(minute: Int) {
        viewModelScope.launch { settings.setCheckInMinute(minute.coerceIn(0, 1439)) }
    }

    override fun pauseDays(days: Int) {
        viewModelScope.launch { settings.pauseDigest(clock.today().plus(DatePeriod(days = days))) }
    }

    override fun resume() {
        viewModelScope.launch { settings.pauseDigest(null) }
    }

    // The setting stays on either way; a refusal only shows the "Notifications are off" row.
    private fun askForAccess() {
        if (granted.value != true) requestPermission.value = true
    }
}
