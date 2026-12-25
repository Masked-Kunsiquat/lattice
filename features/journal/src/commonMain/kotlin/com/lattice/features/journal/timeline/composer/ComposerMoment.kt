package com.lattice.features.journal.timeline.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.lattice.core.ui.components.MomentOfferCard
import com.lattice.core.ui.components.MomentUi
import com.lattice.core.ui.components.momentLineText
import com.lattice.core.ui.platform.AlwaysGrantedNotifications
import com.lattice.core.ui.platform.NotificationAccess
import com.lattice.core.ui.theme.Spacing
import kotlinx.coroutines.delay

/** How long the moment's line stays above the composer, in ms (longer when the accessibility manager asks). */
const val COMPOSER_LINE_MS = 2_000L

/** How long the moment waits for its row to show in the timeline before it shows anyway (a failed read), in ms. */
const val MOMENT_ROW_WAIT_MS = 3_000L

/**
 * Whether the save moment may show: once its row ([savedId]) is [listed] in the timeline (the timeline's query
 * re-runs over every entry, so the row can come after the save), or [MOMENT_ROW_WAIT_MS] after the save if
 * it never does. With no row to wait for it is ready at once.
 */
@Composable
internal fun rememberMomentReady(savedId: Long?, listed: Boolean): Boolean {
    var waited by remember(savedId) { mutableStateOf(false) }
    LaunchedEffect(savedId) {
        if (savedId != null) {
            delay(MOMENT_ROW_WAIT_MS)
            waited = true
        }
    }
    return savedId == null || listed || waited
}

/**
 * The lighter save moment above the composer (#129): the entry's one true line, which goes by itself, and
 * the once-only reminder offer as a small card that stays until answered (swiping it away is "Not now").
 * [onShown] runs once, when the line is gone and the offer, if there is one, is answered. The line is a
 * polite live region, so TalkBack reads it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposerMoment(
    moment: MomentUi,
    notifications: NotificationAccess?,
    onShown: () -> Unit,
    onRemindMe: () -> Unit,
    onNotNow: () -> Unit,
) {
    val shown by rememberUpdatedState(onShown)
    val remindMe by rememberUpdatedState(onRemindMe)
    val notNow by rememberUpdatedState(onNotNow)
    var lineShowing by remember(moment) { mutableStateOf(moment.line != null) }
    var offerOpen by remember(moment) { mutableStateOf(moment.offer) }
    var finished by remember(moment) { mutableStateOf(false) }
    val a11y = LocalAccessibilityManager.current
    val stay = remember(a11y) {
        maxOf(
            COMPOSER_LINE_MS,
            a11y?.calculateRecommendedTimeoutMillis(COMPOSER_LINE_MS, containsIcons = false, containsText = true, containsControls = false) ?: 0L,
        )
    }
    LaunchedEffect(moment) {
        if (moment.line != null) {
            delay(stay)
            lineShowing = false
        }
    }
    LaunchedEffect(lineShowing, offerOpen) {
        if (!lineShowing && !offerOpen && !finished) {
            finished = true
            shown()
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
        val line = moment.line
        if (lineShowing && line != null) {
            Text(
                momentLineText(line),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = Spacing.tight).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (offerOpen) {
            val answer = { block: () -> Unit ->
                if (offerOpen) {
                    offerOpen = false
                    block()
                }
            }
            val dismiss = rememberSwipeToDismissBoxState()
            // Swiping the card away either way is "Not now", and it never asks again.
            LaunchedEffect(dismiss.settledValue) {
                if (dismiss.settledValue != SwipeToDismissBoxValue.Settled) answer { notNow() }
            }
            SwipeToDismissBox(state = dismiss, backgroundContent = {}, modifier = Modifier.testTag("moment-offer")) {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    MomentOfferCard(
                        onRemindMe = {
                            answer {
                                remindMe()
                                (notifications ?: AlwaysGrantedNotifications).request { }
                            }
                        },
                        onNotNow = { answer { notNow() } },
                        modifier = Modifier.fillMaxWidth().padding(Spacing.screen),
                    )
                }
            }
        }
    }
}
