package com.lattice.features.journal.moment

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.ui.components.MomentUi
import com.lattice.core.ui.components.SaveMoment
import com.lattice.core.ui.platform.AlwaysGrantedNotifications
import com.lattice.core.ui.platform.NotificationAccess
import kotlinx.datetime.LocalDate

/**
 * The save moment over a form that has just saved a new entry (#125). [onClose] (the form's own
 * close) runs exactly once: when the moment ends, on a tap, or on Back. Back while the reminder offer
 * is up counts as "Not now". "Remind me" also asks for notification access, as the Reminders page
 * does; [notifications] is null where there is nothing to ask.
 */
@Composable
internal fun MomentOverlay(
    moment: MomentUi,
    today: LocalDate,
    notifications: NotificationAccess?,
    onClose: () -> Unit,
    onRemindMe: () -> Unit,
    onNotNow: () -> Unit,
) {
    val close by rememberUpdatedState(onClose)
    var closed by remember { mutableStateOf(false) }
    val closeOnce = {
        if (!closed) {
            closed = true
            close()
        }
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = !closed,
        onBackCompleted = {
            if (!closed) {
                if (moment.offer) onNotNow()
                closeOnce()
            }
        },
    )
    SaveMoment(
        moment = moment,
        today = today,
        onFinished = closeOnce,
        onRemindMe = {
            onRemindMe()
            (notifications ?: AlwaysGrantedNotifications).request { }
        },
        onNotNow = onNotNow,
    )
}
