package com.lattice.core.ui.components

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The tile wording the check-in and the board's preview share (#169). */
@OptIn(ExperimentalTestApi::class)
class TrackerTileTextTest {
    @Test fun aValueTileShowsItsValue() {
        assertEquals("7.5 h", trackerTileLabel("Sleep", TrackerKind.VALUE, "h", 7.5))
        assertEquals("7", trackerTileLabel("Sleep", TrackerKind.VALUE, "h", 7.0).substringBefore(' '))
        assertEquals("7.5", trackerTileLabel("Sleep", TrackerKind.VALUE, null, 7.5))
        assertEquals("Sleep", trackerTileLabel("Sleep", TrackerKind.VALUE, "h", null))
        assertEquals("Coffee", trackerTileLabel("Coffee", TrackerKind.COUNT, "cups", 3.0))
    }

    @Test fun valuesDropAWholeNumbersPoint() {
        assertEquals("7", formatTrackerValue(7.0))
        assertEquals("7.5", formatTrackerValue(7.5))
    }

    @Test fun theDetailPerKind() = runComposeUiTest {
        val seen = mutableListOf<String?>()
        setContent {
            LatticeTheme {
                seen.clear()
                seen += trackerTileDetail(TrackerKind.TOGGLE, active = true, count = 0, value = null)
                seen += trackerTileDetail(TrackerKind.TOGGLE, active = false, count = 0, value = null)
                seen += trackerTileDetail(TrackerKind.COUNT, active = false, count = 2, value = null)
                seen += trackerTileDetail(TrackerKind.COUNT, active = false, count = 0, value = null)
                seen += trackerTileDetail(TrackerKind.VALUE, active = false, count = 0, value = 7.5)
                seen += trackerTileDetail(TrackerKind.VALUE, active = false, count = 0, value = null)
            }
        }
        waitForIdle()
        assertEquals(listOf("Added today", null, "2 today", null, "Today", null), seen)
    }

    /** #186: a check-in on another day doesn't say "today". */
    @Test fun anotherDaysDetailSaysThatDay() = runComposeUiTest {
        val seen = mutableListOf<String?>()
        setContent {
            LatticeTheme {
                seen.clear()
                seen += trackerTileDetail(TrackerKind.TOGGLE, active = true, count = 0, value = null, today = false)
                seen += trackerTileDetail(TrackerKind.COUNT, active = false, count = 1, value = null, today = false)
                seen += trackerTileDetail(TrackerKind.VALUE, active = false, count = 0, value = 7.5, today = false)
                seen += trackerTileDetail(TrackerKind.TOGGLE, active = false, count = 0, value = null, today = false)
            }
        }
        waitForIdle()
        assertEquals(listOf("Added that day", "1 that day", "That day", null), seen)
    }

    @Test fun theCheckInShowsSeven() = assertEquals(7, TRACKERS_SHOWN)
}
