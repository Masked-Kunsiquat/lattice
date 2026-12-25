package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.settings.ReminderScheduleException
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.time.untilDayCheck
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.reminders_schedule_failed
import com.lattice.features.settings.resources.settings_save_failed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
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
    /** The day the page was last read for ("Paused until" leaves out this year); null in hand-built states. */
    val today: LocalDate? = null,
    val checkInEnabled: Boolean = false,
    val checkInMinute: Int = 1260,
    /** A reminder is on but the system blocks Lattice's notifications. */
    val notificationsOff: Boolean = false,
    /** One-shot: the screen should ask for notification access, then call [RemindersViewModel.requestHandled]. */
    val requestPermission: Boolean = false,
    val loaded: Boolean = false,
    /** The preferences could not be read: the page shows a message and Retry, not the controls. */
    val loadError: Boolean = false,
    /** One-shot snackbar text (a failed save); the screen calls [RemindersViewModel.messageShown]. */
    val message: UiText? = null,
)

interface RemindersActions {
    fun setDigestEnabled(enabled: Boolean)
    fun setDigestMinute(minute: Int)
    fun pauseDays(days: Int)
    fun resume()
    fun setCheckInEnabled(enabled: Boolean)
    fun setCheckInMinute(minute: Int)

    /** Reads the preferences again after [RemindersUiState.loadError]. */
    fun retryLoad()
}

@OptIn(ExperimentalCoroutinesApi::class)
class RemindersViewModel(
    private val settings: ReminderSettings,
    private val clock: AppClock,
) : ViewModel(), RemindersActions {
    // Null until the screen first reports the system state. The ViewModel holds no platform object:
    // the screen owns the NotificationAccess (it is tied to the Activity) and reports back.
    private val granted = MutableStateFlow<Boolean?>(null)
    private val requestPermission = MutableStateFlow(false)
    private val message = MutableStateFlow<UiText?>(null)

    // Bumped on resume, so the day is read again then (and the midnight wait restarts).
    private val dayCheck = MutableStateFlow(0)

    // Read again on resume and, while the page is open, at each midnight and at least every minute:
    // a pause that ends while the page stays open gives way to the pause chips with no tap.
    private val today: Flow<LocalDate> = dayCheck.transformLatest {
        while (true) {
            emit(clock.today())
            delay(untilDayCheck(clock.now(), clock.timeZone()))
        }
    }.distinctUntilChanged()

    // Each Retry re-subscribes to the preferences.
    private val attempt = MutableStateFlow(0)

    /** The stored settings; null when they could not be read (never defaults: those would read as "off"). */
    private val stored: Flow<Five?> = attempt.flatMapLatest {
        combine(
            settings.digestEnabled,
            settings.digestMinute,
            settings.pausedUntil,
            settings.checkInEnabled,
            settings.checkInMinute,
        ) { digest, digestAt, paused, checkIn, checkInAt ->
            Five(digest, digestAt, paused, checkIn, checkInAt) as Five?
        }.catch { e ->
            if (e is CancellationException) throw e
            emit(null)
        }
    }

    val state: StateFlow<RemindersUiState> = combine(stored, granted, requestPermission, today, message) { f, ok, ask, day, text ->
        if (f == null) {
            RemindersUiState(loadError = true, message = text)
        } else {
            RemindersUiState(
                digestEnabled = f.digest,
                digestMinute = f.digestAt,
                pausedUntil = f.paused?.takeIf { day < it },
                today = day,
                checkInEnabled = f.checkIn,
                checkInMinute = f.checkInAt,
                notificationsOff = (f.digest || f.checkIn) && ok == false,
                requestPermission = ask,
                loaded = true,
                message = text,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RemindersUiState())

    private data class Five(val digest: Boolean, val digestAt: Int, val paused: LocalDate?, val checkIn: Boolean, val checkInAt: Int)

    /** The system state, read by the screen (on resume, or after a request). Also re-reads today. */
    fun refreshAccess(granted: Boolean) {
        this.granted.value = granted
        dayCheck.update { it + 1 }
    }

    /** The answer to a permission request the screen made. */
    fun onAccessResult(granted: Boolean) = refreshAccess(granted)

    /** The screen has seen [RemindersUiState.requestPermission]. */
    fun requestHandled() {
        requestPermission.value = false
    }

    /** The screen has shown [RemindersUiState.message]. */
    fun messageShown() {
        message.value = null
    }

    override fun retryLoad() {
        attempt.update { it + 1 }
    }

    override fun setDigestEnabled(enabled: Boolean) {
        save { settings.setDigestEnabled(enabled) }
        if (enabled) askForAccess()
    }

    override fun setCheckInEnabled(enabled: Boolean) {
        save { settings.setCheckInEnabled(enabled) }
        if (enabled) askForAccess()
    }

    override fun setDigestMinute(minute: Int) {
        save { settings.setDigestMinute(minute.coerceIn(0, 1439)) }
    }

    override fun setCheckInMinute(minute: Int) {
        save { settings.setCheckInMinute(minute.coerceIn(0, 1439)) }
    }

    override fun pauseDays(days: Int) {
        save { settings.pauseDigest(clock.today().plus(DatePeriod(days = days))) }
    }

    override fun resume() {
        save { settings.pauseDigest(null) }
    }

    /** Runs one write; a failure becomes a message instead of crashing the app. */
    private fun save(write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ReminderScheduleException) {
                message.value = uiText(Res.string.reminders_schedule_failed)
            } catch (e: Exception) {
                message.value = uiText(Res.string.settings_save_failed)
            }
        }
    }

    // The setting stays on either way; a refusal only shows the "Notifications are off" row.
    private fun askForAccess() {
        if (granted.value != true) requestPermission.value = true
    }
}
