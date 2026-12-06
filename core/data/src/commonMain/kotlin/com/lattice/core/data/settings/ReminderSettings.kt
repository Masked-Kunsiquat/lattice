package com.lattice.core.data.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

/**
 * Digest and check-in reminder preferences. Not in the database and not backed up.
 *
 * The flows throw if the preferences cannot be read (they never fall back to defaults, which would
 * read as "off"). A setter throws if the write fails; if the write succeeded but rescheduling the
 * reminders did not, it throws [ReminderScheduleException] (the new value is kept).
 */
interface ReminderSettings {
    val digestEnabled: Flow<Boolean>
    val digestMinute: Flow<Int>
    val pausedUntil: Flow<LocalDate?>
    val checkInEnabled: Flow<Boolean>
    val checkInMinute: Flow<Int>

    suspend fun setDigestEnabled(enabled: Boolean)
    suspend fun setDigestMinute(minute: Int)
    suspend fun pauseDigest(until: LocalDate?)
    suspend fun setCheckInEnabled(enabled: Boolean)
    suspend fun setCheckInMinute(minute: Int)
}

/** The setting was saved, but the reminders could not be rescheduled with it. */
class ReminderScheduleException(cause: Throwable) : Exception("reminder scheduling failed", cause)
