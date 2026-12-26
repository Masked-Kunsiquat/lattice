package com.lattice.features.journal.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.TRACKERS_SHOWN
import com.lattice.core.ui.components.TrackerTile
import com.lattice.core.ui.components.formatTrackerValue
import com.lattice.core.ui.components.trackerTileDetail
import com.lattice.core.ui.components.trackerTileLabel
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.form_today_so_far
import com.lattice.features.journal.resources.form_trackers_more
import com.lattice.features.journal.resources.form_trackers_title
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The tracker tiles, two a row: the first [TRACKERS_SHOWN], then "N more". A value tracker's field opens under its row. */
@Composable
internal fun TrackersCard(state: EntryFormUiState, actions: EntryFormActions) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var valueOpen by rememberSaveable { mutableStateOf<Long?>(null) }
    // A tracker past the first ones that already holds a tap (a restored draft, an edit's off-board
    // tile) opens the rest, and they stay open when that tap is undone.
    val hiddenHoldsTap = state.board.drop(TRACKERS_SHOWN).any { it.tapped }
    LaunchedEffect(hiddenHoldsTap) { if (hiddenHoldsTap) expanded = true }
    val showAll = expanded || state.board.size <= TRACKERS_SHOWN || hiddenHoldsTap

    SectionCard(title = stringResource(Res.string.form_trackers_title)) {
        if (state.earlierToday.isNotEmpty()) {
            // What today's earlier entries logged; a count adds this form's taps.
            Text(
                stringResource(Res.string.form_today_so_far, state.earlierToday.joinToString(" · ") { it.describe() }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("earlier-today"),
            )
        }
        (if (showAll) state.board else state.board.take(TRACKERS_SHOWN)).chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                row.forEach { tracker ->
                    TrackerTile(
                        emoji = tracker.emoji,
                        label = trackerTileLabel(tracker.label, tracker.kind, tracker.unit, tracker.value),
                        detail = trackerTileDetail(tracker.kind, tracker.active, tracker.count, tracker.value, today = state.isToday),
                        selected = tracker.tapped,
                        onClick = {
                            if (tracker.kind == TrackerKind.VALUE) {
                                valueOpen = if (valueOpen == tracker.id) null else tracker.id
                            } else {
                                actions.tapTracker(tracker.id)
                            }
                        },
                        onLongClick = {
                            actions.resetTracker(tracker.id)
                            if (valueOpen == tracker.id) valueOpen = null
                        },
                        modifier = Modifier.weight(1f).testTag("tracker-${tracker.id}"),
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            row.firstOrNull { it.id == valueOpen && it.kind == TrackerKind.VALUE }?.let { tracker ->
                ValueField(tracker, onValue = { actions.setTrackerValue(tracker.id, it) })
            }
        }
        if (!showAll) {
            val count = state.board.size - TRACKERS_SHOWN
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth().testTag("tracker-more"),
            ) { Text(pluralStringResource(Res.plurals.form_trackers_more, count, count)) }
        }
    }
}

@Composable
private fun ValueField(tracker: BoardTracker, onValue: (Double?) -> Unit) {
    // Local text so partial input ("1.") isn't rewritten by the parsed value.
    var text by remember(tracker.id) { mutableStateOf(tracker.value?.let(::formatTrackerValue).orEmpty()) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onValue(it.trim().toDoubleOrNull())
        },
        label = { Text(listOfNotNull(tracker.label, tracker.unit).joinToString(" · ")) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag("tracker-value-${tracker.id}"),
    )
}

/** "☕ Coffee ×3", "🍷 Alcohol", "😴 Sleep 7 h". */
internal fun EarlierTracker.describe(): String = buildString {
    append(emoji).append(' ').append(label)
    when (kind) {
        TrackerKind.COUNT -> amount?.let { append(" ×").append(formatTrackerValue(it)) }

        TrackerKind.VALUE -> amount?.let {
            append(' ').append(formatTrackerValue(it))
            unit?.let { u -> append(' ').append(u) }
        }

        TrackerKind.TOGGLE -> Unit
    }
}
