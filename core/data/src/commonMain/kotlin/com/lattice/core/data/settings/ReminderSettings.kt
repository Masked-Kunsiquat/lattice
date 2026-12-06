package com.lattice.core.data.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

/** Digest and check-in reminder preferences. Not in the database and not backed up. */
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
