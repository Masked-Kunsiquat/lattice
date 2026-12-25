package com.lattice.features.journal.moment

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.components.MOMENT_MS
import com.lattice.core.ui.components.MomentUi
import com.lattice.core.ui.platform.NotificationAccess
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

/** The form closes exactly once after its save moment (#125); "Remind me" asks for notifications. */
@OptIn(ExperimentalTestApi::class)
class MomentOverlayTest {
    private class Access : NotificationAccess {
        var requests = 0
        override fun isGranted() = false
        override fun request(onResult: (Boolean) -> Unit) {
            requests++
            onResult(false)
        }
        override fun openSystemSettings() = Unit
    }

    private fun moment(offer: Boolean) = MomentUi(Face.GOOD, null, LocalDateTime(2026, 12, 16, 20, 15), null, offer)

    @Test fun aTapThenTheTimerClosesOnce() = runComposeUiTest {
        var closed = 0
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme { MomentOverlay(moment(false), LocalDate(2026, 12, 16), null, onClose = { closed++ }, onRemindMe = {}, onNotNow = {}) }
        }
        onNodeWithTag("save-moment").performClick()
        mainClock.advanceTimeBy(MOMENT_MS + 500)
        assertEquals(1, closed)
    }

    @Test fun remindMeAsksForNotificationsAndCloses() = runComposeUiTest {
        var closed = 0
        var reminded = 0
        val access = Access()
        mainClock.autoAdvance = false
        setContent {
            LatticeTheme {
                MomentOverlay(moment(true), LocalDate(2026, 12, 16), access, onClose = { closed++ }, onRemindMe = { reminded++ }, onNotNow = {})
            }
        }
        onNodeWithTag("moment-remind-me").performClick()
        mainClock.advanceTimeBy(100)
        assertEquals(1, reminded)
        assertEquals(1, access.requests)
        assertEquals(1, closed)
    }
}
