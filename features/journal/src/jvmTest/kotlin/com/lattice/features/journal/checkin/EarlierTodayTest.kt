package com.lattice.features.journal.checkin

import com.lattice.core.data.db.TrackerKind
import kotlin.test.Test
import kotlin.test.assertEquals

class EarlierTodayTest {
    @Test fun countShowsTheDayTotal() =
        assertEquals("☕ Coffee ×3", EarlierTracker(1, "☕", "Coffee", TrackerKind.COUNT, null, 3.0).describe())

    @Test fun valueShowsTheLastValueAndUnit() =
        assertEquals("😴 Sleep 7.5 h", EarlierTracker(2, "😴", "Sleep", TrackerKind.VALUE, "h", 7.5).describe())

    @Test fun toggleShowsOnlyItsName() =
        assertEquals("🚶 Walk", EarlierTracker(3, "🚶", "Walk", TrackerKind.TOGGLE, null, null).describe())
}
