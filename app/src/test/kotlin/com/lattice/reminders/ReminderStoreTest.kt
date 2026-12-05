package com.lattice.reminders

import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderStoreTest {
    @Test fun minutesClampToTheDay() {
        assertEquals(0, clampMinute(-5))
        assertEquals(1140, clampMinute(1140))
        assertEquals(1439, clampMinute(1440))
    }
}
