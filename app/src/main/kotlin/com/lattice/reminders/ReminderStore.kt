package com.lattice.reminders

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate

private val Context.remindersStore by preferencesDataStore(name = "reminders")

private val DIGEST_ENABLED = booleanPreferencesKey("digest_enabled")
private val DIGEST_MINUTE = intPreferencesKey("digest_minute")
private val PAUSED_UNTIL = stringPreferencesKey("digest_paused_until")
private val CHECKIN_ENABLED = booleanPreferencesKey("checkin_enabled")
private val CHECKIN_MINUTE = intPreferencesKey("checkin_minute")
private val SUGGESTIONS_ENABLED = booleanPreferencesKey("suggestions_enabled")

internal const val DEFAULT_DIGEST_MINUTE = 1140
internal const val DEFAULT_CHECKIN_MINUTE = 1260

/** Minute of day, kept inside 0..1439 (DigestRules.nextRun throws outside it). */
internal fun clampMinute(minute: Int): Int = minute.coerceIn(0, 1439)

/**
 * The reminder and suggestion preferences, in one DataStore ("reminders"). Not in the database and
 * not backed up. Defaults: digest off at 19:00, check-in reminder off at 21:00, suggestions off.
 */
class ReminderStore(context: Context) : ReminderSettings, SuggestionSettings {
    private val store = context.applicationContext.remindersStore
    private val data: Flow<Preferences> get() = store.data

    override val digestEnabled: Flow<Boolean> = data.map { it[DIGEST_ENABLED] ?: false }
    override val digestMinute: Flow<Int> = data.map { clampMinute(it[DIGEST_MINUTE] ?: DEFAULT_DIGEST_MINUTE) }
    override val pausedUntil: Flow<LocalDate?> = data.map { p -> p[PAUSED_UNTIL]?.let { runCatching { LocalDate.parse(it) }.getOrNull() } }
    override val checkInEnabled: Flow<Boolean> = data.map { it[CHECKIN_ENABLED] ?: false }
    override val checkInMinute: Flow<Int> = data.map { clampMinute(it[CHECKIN_MINUTE] ?: DEFAULT_CHECKIN_MINUTE) }
    override val enabled: Flow<Boolean> = data.map { it[SUGGESTIONS_ENABLED] ?: false }

    override suspend fun setDigestEnabled(enabled: Boolean) {
        store.edit { it[DIGEST_ENABLED] = enabled }
    }

    override suspend fun setDigestMinute(minute: Int) {
        store.edit { it[DIGEST_MINUTE] = clampMinute(minute) }
    }

    override suspend fun pauseDigest(until: LocalDate?) {
        store.edit { if (until == null) it.remove(PAUSED_UNTIL) else it[PAUSED_UNTIL] = until.toString() }
    }

    override suspend fun setCheckInEnabled(enabled: Boolean) {
        store.edit { it[CHECKIN_ENABLED] = enabled }
    }

    override suspend fun setCheckInMinute(minute: Int) {
        store.edit { it[CHECKIN_MINUTE] = clampMinute(minute) }
    }

    override suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[SUGGESTIONS_ENABLED] = enabled }
    }
}
