package com.lattice.reminders

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lattice.core.data.settings.ReminderScheduleException
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate

private val Context.remindersStore by preferencesDataStore(name = "reminders")

private val DIGEST_ENABLED = booleanPreferencesKey("digest_enabled")
private val DIGEST_MINUTE = intPreferencesKey("digest_minute")
private val PAUSED_UNTIL = stringPreferencesKey("digest_paused_until")
private val CHECKIN_ENABLED = booleanPreferencesKey("checkin_enabled")
private val CHECKIN_MINUTE = intPreferencesKey("checkin_minute")
private val CHECKIN_OFFERED = booleanPreferencesKey("check_in_offered")
private val SUGGESTIONS_ENABLED = booleanPreferencesKey("suggestions_enabled")
private val LAST_DIGEST_ON = stringPreferencesKey("last_digest_on")
private val LAST_CHECKIN_ON = stringPreferencesKey("last_checkin_reminder_on")

internal const val DEFAULT_DIGEST_MINUTE = 1140
internal const val DEFAULT_CHECKIN_MINUTE = 1260

/** Minute of day, kept inside 0..1439 (DigestRules.nextRun throws outside it). */
internal fun clampMinute(minute: Int): Int = minute.coerceIn(0, 1439)

/**
 * The reminder and suggestion preferences, in one DataStore ("reminders"). Not in the database and
 * not backed up. Defaults: digest off at 19:00, check-in reminder off at 21:00, suggestions off.
 *
 * It also keeps the workers' bookkeeping: the day each reminder last reached a decision
 * ([lastDigestOn], [lastCheckInReminderOn]), which makes each at most once a day.
 *
 * Every [ReminderSettings] setter calls [afterSettingsChange] once written (in the app,
 * [ReminderScheduler.reschedule]); suggestion and bookkeeping setters do not.
 */
class ReminderStore internal constructor(
    private val store: DataStore<Preferences>,
    private val afterSettingsChange: suspend () -> Unit,
) : ReminderSettings, SuggestionSettings {

    /** The scheduler is lazy: it needs this store, and it is first used only after a setter runs. */
    constructor(context: Context, scheduler: Lazy<ReminderScheduler>) :
        this(context.applicationContext.remindersStore, { scheduler.value.reschedule() })

    private val data: Flow<Preferences> get() = store.data

    override val digestEnabled: Flow<Boolean> = data.map { it[DIGEST_ENABLED] ?: false }
    override val digestMinute: Flow<Int> = data.map { clampMinute(it[DIGEST_MINUTE] ?: DEFAULT_DIGEST_MINUTE) }
    override val pausedUntil: Flow<LocalDate?> = data.map { it[PAUSED_UNTIL].toDateOrNull() }
    override val checkInEnabled: Flow<Boolean> = data.map { it[CHECKIN_ENABLED] ?: false }
    override val checkInMinute: Flow<Int> = data.map { clampMinute(it[CHECKIN_MINUTE] ?: DEFAULT_CHECKIN_MINUTE) }
    override val checkInOffered: Flow<Boolean> = data.map { it[CHECKIN_OFFERED] ?: false }
    override val enabled: Flow<Boolean> = data.map { it[SUGGESTIONS_ENABLED] ?: false }

    /** The day the digest worker last reached a decision (sent or skipped, R4). */
    val lastDigestOn: Flow<LocalDate?> = data.map { it[LAST_DIGEST_ON].toDateOrNull() }

    /** The day the check-in reminder worker last reached a decision. */
    val lastCheckInReminderOn: Flow<LocalDate?> = data.map { it[LAST_CHECKIN_ON].toDateOrNull() }

    override suspend fun setDigestEnabled(enabled: Boolean) {
        store.edit { it[DIGEST_ENABLED] = enabled }
        rescheduleAfterChange()
    }

    override suspend fun setDigestMinute(minute: Int) {
        store.edit { it[DIGEST_MINUTE] = clampMinute(minute) }
        rescheduleAfterChange()
    }

    override suspend fun pauseDigest(until: LocalDate?) {
        store.edit { if (until == null) it.remove(PAUSED_UNTIL) else it[PAUSED_UNTIL] = until.toString() }
        rescheduleAfterChange()
    }

    override suspend fun setCheckInEnabled(enabled: Boolean) {
        store.edit { it[CHECKIN_ENABLED] = enabled }
        rescheduleAfterChange()
    }

    override suspend fun setCheckInMinute(minute: Int) {
        store.edit { it[CHECKIN_MINUTE] = clampMinute(minute) }
        rescheduleAfterChange()
    }

    override suspend fun markCheckInOffered() {
        store.edit { it[CHECKIN_OFFERED] = true }
    }

    override suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[SUGGESTIONS_ENABLED] = enabled }
    }

    /** The write is done; a scheduling failure becomes [ReminderScheduleException] (the value stays). */
    private suspend fun rescheduleAfterChange() {
        try {
            afterSettingsChange()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ReminderScheduleException(e)
        }
    }

    suspend fun recordDigestOn(day: LocalDate) {
        store.edit { it[LAST_DIGEST_ON] = day.toString() }
    }

    suspend fun recordCheckInReminderOn(day: LocalDate) {
        store.edit { it[LAST_CHECKIN_ON] = day.toString() }
    }

    /** Debug only (the `digest_now` hook): lets today's digest run again. */
    suspend fun clearLastDigestOn() {
        store.edit { it.remove(LAST_DIGEST_ON) }
    }
}

private fun String?.toDateOrNull(): LocalDate? = this?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
