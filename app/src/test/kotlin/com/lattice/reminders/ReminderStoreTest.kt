package com.lattice.reminders

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.lattice.core.data.settings.ReminderScheduleException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReminderStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var changes = 0

    private fun store() = ReminderStore(
        PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("reminders.preferences_pb") },
        afterSettingsChange = { changes++ },
    )

    @After fun tearDown() = scope.cancel()

    @Test fun minutesClampToTheDay() {
        assertEquals(0, clampMinute(-5))
        assertEquals(1140, clampMinute(1140))
        assertEquals(1439, clampMinute(1440))
    }

    @Test fun defaults() = runBlocking {
        val s = store()
        assertFalse(s.digestEnabled.first())
        assertEquals(1140, s.digestMinute.first())
        assertNull(s.pausedUntil.first())
        assertFalse(s.checkInEnabled.first())
        assertEquals(1260, s.checkInMinute.first())
        assertFalse(s.enabled.first())
        assertNull(s.lastDigestOn.first())
        assertNull(s.lastCheckInReminderOn.first())
    }

    @Test fun roundTripsEverySetting() = runBlocking {
        val s = store()
        s.setDigestEnabled(true)
        s.setDigestMinute(2000)
        s.pauseDigest(LocalDate(2026, 12, 11))
        s.setCheckInEnabled(true)
        s.setCheckInMinute(-1)
        s.setEnabled(true)
        s.recordDigestOn(LocalDate(2026, 12, 4))
        s.recordCheckInReminderOn(LocalDate(2026, 12, 3))

        assertTrue(s.digestEnabled.first())
        assertEquals(1439, s.digestMinute.first())
        assertEquals(LocalDate(2026, 12, 11), s.pausedUntil.first())
        assertTrue(s.checkInEnabled.first())
        assertEquals(0, s.checkInMinute.first())
        assertTrue(s.enabled.first())
        assertEquals(LocalDate(2026, 12, 4), s.lastDigestOn.first())
        assertEquals(LocalDate(2026, 12, 3), s.lastCheckInReminderOn.first())

        s.pauseDigest(null)
        s.clearLastDigestOn()
        assertNull(s.pausedUntil.first())
        assertNull(s.lastDigestOn.first())
    }

    @Test fun onlyReminderSettersReschedule() = runBlocking {
        val s = store()
        s.setDigestEnabled(true)
        s.setDigestMinute(600)
        s.pauseDigest(null)
        s.setCheckInEnabled(true)
        s.setCheckInMinute(600)
        assertEquals(5, changes)
        // Suggestions and the workers' own bookkeeping do not move the schedule.
        s.setEnabled(true)
        s.recordDigestOn(LocalDate(2026, 12, 4))
        s.recordCheckInReminderOn(LocalDate(2026, 12, 4))
        s.clearLastDigestOn()
        assertEquals(5, changes)
    }

    /** The save moment offers the check-in reminder once (#125); marking it never moves the schedule. */
    @Test fun theCheckInOfferIsMarkedOnce() = runBlocking {
        val s = store()
        assertFalse(s.checkInOffered.first())
        s.markCheckInOffered()
        assertTrue(s.checkInOffered.first())
        assertEquals(0, changes)
    }

    @Test fun aSchedulingFailureKeepsTheValueAndSaysSo() = runBlocking {
        val s = ReminderStore(
            PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("failing.preferences_pb") },
            afterSettingsChange = { throw IllegalStateException("enqueue failed") },
        )
        val thrown = runCatching { s.setDigestEnabled(true) }.exceptionOrNull()
        assertTrue(thrown is ReminderScheduleException)
        assertTrue(s.digestEnabled.first())
    }
}
