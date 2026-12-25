package com.lattice.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure halves of the snooze broadcast. A real [android.os.Bundle] cannot be built in a plain JVM
 * test (no Robolectric here), so the Bundle wrappers are thin and these test what they carry.
 */
class SnoozeIntentTest {
    @Test fun roundTripsKeysAndDays() {
        val extras = snoozeExtras(listOf("date:4", "touch:9"), 7)

        @Suppress("UNCHECKED_CAST")
        val parsed = parseSnooze(extras[EXTRA_SNOOZE_KEYS] as Array<String>?, extras[EXTRA_SNOOZE_DAYS] as Int?)
        assertEquals(SnoozeRequest(listOf("date:4", "touch:9"), 7), parsed)
    }

    @Test fun missingExtrasParseToNothing() {
        assertNull(parseSnooze(null, null))
        assertNull(parseSnooze(arrayOf("date:4"), null))
        assertNull(parseSnooze(null, 1))
        assertNull(parseSnooze(emptyArray(), 1))
    }

    @Test fun onlyOneDayOrOneWeek() {
        assertNull(parseSnooze(arrayOf("date:4"), 0))
        assertNull(parseSnooze(arrayOf("date:4"), 3))
        assertEquals(SnoozeRequest(listOf("date:4"), 1), parseSnooze(arrayOf("date:4"), 1))
    }

    @Test fun blankKeysAreDropped() {
        assertEquals(SnoozeRequest(listOf("touch:2"), 1), parseSnooze(arrayOf("", " ", "touch:2"), 1))
        assertNull(parseSnooze(arrayOf(""), 1))
    }

    @Test fun aSnoozeCancelsOnlyItsOwnDigest() {
        assertTrue(snoozeMayCancelDigest(listOf("date:4", "touch:9"), listOf("touch:9", "date:4")))
        assertFalse(snoozeMayCancelDigest(listOf("date:4"), listOf("date:4", "touch:9")))
        assertFalse(snoozeMayCancelDigest(listOf("date:4"), listOf("touch:9")))
        assertFalse(snoozeMayCancelDigest(listOf("date:4"), null))
    }
}
