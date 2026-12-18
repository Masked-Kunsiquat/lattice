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

    /** Whether the save moment has offered the check-in reminder (#125): it asks once, ever. */
    val checkInOffered: Flow<Boolean>

    suspend fun setDigestEnabled(enabled: Boolean)
    suspend fun setDigestMinute(minute: Int)
    suspend fun pauseDigest(until: LocalDate?)
    suspend fun setCheckInEnabled(enabled: Boolean)
    suspend fun setCheckInMinute(minute: Int)

    /** Records that the offer was answered; never reschedules. */
    suspend fun markCheckInOffered()
}

/** The setting was saved, but the reminders could not be rescheduled with it. */
class ReminderScheduleException(cause: Throwable) : Exception("reminder scheduling failed", cause)
