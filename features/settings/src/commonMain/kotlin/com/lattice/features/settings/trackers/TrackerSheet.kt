package com.lattice.features.settings.trackers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.components.TrackerTile
import com.lattice.core.ui.components.trackerTileDetail
import com.lattice.core.ui.components.trackerTileLabel
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.TrackerDraft
import com.lattice.features.settings.TrackerError
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.cancel
import com.lattice.features.settings.resources.save
import com.lattice.features.settings.resources.tracker_add
import com.lattice.features.settings.resources.tracker_archive
import com.lattice.features.settings.resources.tracker_edit_title
import com.lattice.features.settings.resources.tracker_emoji
import com.lattice.features.settings.resources.tracker_error_label
import com.lattice.features.settings.resources.tracker_error_other
import com.lattice.features.settings.resources.tracker_error_tag
import com.lattice.features.settings.resources.tracker_error_tag_taken
import com.lattice.features.settings.resources.tracker_kind
import com.lattice.features.settings.resources.tracker_kind_count_note
import com.lattice.features.settings.resources.tracker_kind_count_title
import com.lattice.features.settings.resources.tracker_kind_toggle_note
import com.lattice.features.settings.resources.tracker_kind_toggle_title
import com.lattice.features.settings.resources.tracker_kind_value_note
import com.lattice.features.settings.resources.tracker_kind_value_title
import com.lattice.features.settings.resources.tracker_label
import com.lattice.features.settings.resources.tracker_on_board_switch
import com.lattice.features.settings.resources.tracker_restore
import com.lattice.features.settings.resources.tracker_shows_as
import com.lattice.features.settings.resources.tracker_tag
import com.lattice.features.settings.resources.tracker_tag_fixed_note
import com.lattice.features.settings.resources.tracker_tag_new_note
import com.lattice.features.settings.resources.tracker_tag_placeholder
import com.lattice.features.settings.resources.tracker_unit
import org.jetbrains.compose.resources.stringResource

/** The sample a preview shows: a count of 2, a value of 7.5, a toggle tapped. */
private const val PREVIEW_COUNT = 2
private const val PREVIEW_VALUE = 7.5

/** The editor sheet (#169): add ([initial] null) or edit a tracker. See [TrackerSheetContent]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackerSheet(
    initial: TrackerEntity?,
    error: TrackerError?,
    onChange: () -> Unit,
    onSave: (TrackerDraft) -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        TrackerSheetContent(initial, error, onChange, onSave, onArchive, onRestore, onCancel = onDismiss)
    }
}

/**
 * The editor's form: the emoji beside the name, the tag (set only when adding: entries name it),
 * the kind with what it means, the unit for counts and values, whether it's on the check-in, and
 * a "Shows as" tile drawn exactly as the check-in draws a tapped one. Its actions are Cancel when
 * adding, Archive when editing, Restore when editing an archived tracker, and Save. The form
 * survives rotation.
 */
@Composable
internal fun TrackerSheetContent(
    initial: TrackerEntity?,
    error: TrackerError?,
    onChange: () -> Unit,
    onSave: (TrackerDraft) -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val adding = initial == null
    // Keyed to the tracker, so the form never carries one tracker's edits into another's.
    var tag by rememberSaveable(initial?.id) { mutableStateOf(initial?.tag.orEmpty()) }
    var label by rememberSaveable(initial?.id) { mutableStateOf(initial?.label.orEmpty()) }
    var emoji by rememberSaveable(initial?.id) { mutableStateOf(initial?.emoji ?: "⭐") }
    var kind by rememberSaveable(initial?.id) { mutableStateOf(initial?.kind ?: TrackerKind.TOGGLE) }
    var unit by rememberSaveable(initial?.id) { mutableStateOf(initial?.unit.orEmpty()) }
    var onBoard by rememberSaveable(initial?.id) { mutableStateOf(initial?.onBoard ?: true) }

    Column(
        // Scrolls, so the keyboard never hides Save.
        modifier = modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.screen).padding(bottom = Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.item),
    ) {
        Text(
            stringResource(if (adding) Res.string.tracker_add else Res.string.tracker_edit_title),
            style = MaterialTheme.typography.titleLarge,
        )
        val emojiDescription = stringResource(Res.string.tracker_emoji)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item), verticalAlignment = Alignment.Top) {
            OutlinedTextField(
                value = emoji,
                onValueChange = { emoji = it.take(16); onChange() },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
                modifier = Modifier.width(EMOJI_BOX).semantics { contentDescription = emojiDescription }.testTag("tracker-emoji"),
            )
            OutlinedTextField(
                value = label,
                onValueChange = { label = it; onChange() },
                label = { Text(stringResource(Res.string.tracker_label)) },
                singleLine = true,
                isError = error == TrackerError.BlankLabel,
                supportingText = if (error == TrackerError.BlankLabel) {
                    { Text(stringResource(Res.string.tracker_error_label)) }
                } else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f).testTag("tracker-name"),
            )
        }
        val tagError = error == TrackerError.InvalidTag || error == TrackerError.TagTaken
        OutlinedTextField(
            value = tag,
            onValueChange = { tag = it; onChange() },
            label = { Text(stringResource(Res.string.tracker_tag)) },
            prefix = { Text("#") },
            enabled = adding,
            singleLine = true,
            isError = tagError,
            supportingText = {
                Text(
                    when {
                        error == TrackerError.InvalidTag -> stringResource(Res.string.tracker_error_tag)
                        error == TrackerError.TagTaken -> stringResource(Res.string.tracker_error_tag_taken)
                        adding -> stringResource(
                            Res.string.tracker_tag_new_note,
                            tag.trim().removePrefix("#").ifEmpty { stringResource(Res.string.tracker_tag_placeholder) },
                        )
                        else -> stringResource(Res.string.tracker_tag_fixed_note, tag)
                    },
                )
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
            modifier = Modifier.fillMaxWidth().testTag("tracker-tag"),
        )
        Text(stringResource(Res.string.tracker_kind), style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            TrackerKind.entries.forEachIndexed { index, k ->
                SegmentedButton(
                    selected = kind == k,
                    onClick = {
                        kind = k
                        // A toggle has no unit: switching to one drops it, as saving would.
                        if (k == TrackerKind.TOGGLE) unit = ""
                        onChange()
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, TrackerKind.entries.size),
                    label = { Text(k.title()) },
                )
            }
        }
        Text(kind.note(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (kind != TrackerKind.TOGGLE) {
            OutlinedTextField(
                value = unit,
                onValueChange = { unit = it; onChange() },
                label = { Text(stringResource(Res.string.tracker_unit)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("tracker-unit"),
            )
        }
        // One toggleable row: the label and the switch are a single accessibility node.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = onBoard, role = Role.Switch, onValueChange = { onBoard = it })
                .padding(vertical = Spacing.tight)
                .testTag("on-board-switch"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.tracker_on_board_switch), modifier = Modifier.weight(1f))
            Switch(checked = onBoard, onCheckedChange = null)
        }
        Text(stringResource(Res.string.tracker_shows_as), style = MaterialTheme.typography.labelLarge)
        // At the check-in's half width, as a tapped tile; a picture, not a control.
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
            val name = label.trim().ifEmpty { stringResource(Res.string.tracker_label) }
            val value = PREVIEW_VALUE.takeIf { kind == TrackerKind.VALUE }
            TrackerTile(
                emoji = emoji,
                label = trackerTileLabel(name, kind, unit.trim().ifEmpty { null }, value),
                detail = trackerTileDetail(kind, active = true, count = PREVIEW_COUNT, value = value),
                selected = true,
                onClick = null,
                modifier = Modifier.weight(1f).testTag("tracker-preview"),
            )
            Spacer(Modifier.weight(1f))
        }
        if (error == TrackerError.Other) {
            Text(stringResource(Res.string.tracker_error_other), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            // The secondary action takes what Save leaves, so Save is never squeezed out.
            Box(Modifier.weight(1f)) {
                when {
                    adding -> TextButton(onClick = onCancel) { Text(stringResource(Res.string.cancel)) }
                    initial?.archived == true -> TextButton(onClick = onRestore) { Text(stringResource(Res.string.tracker_restore)) }
                    else -> TextButton(onClick = onArchive) { Text(stringResource(Res.string.tracker_archive)) }
                }
            }
            Button(onClick = { onSave(TrackerDraft(tag, label, emoji, kind, unit, onBoard)) }) {
                Text(stringResource(Res.string.save))
            }
        }
    }
}

private val EMOJI_BOX = 72.dp

@Composable
private fun TrackerKind.title(): String = when (this) {
    TrackerKind.TOGGLE -> stringResource(Res.string.tracker_kind_toggle_title)
    TrackerKind.COUNT -> stringResource(Res.string.tracker_kind_count_title)
    TrackerKind.VALUE -> stringResource(Res.string.tracker_kind_value_title)
}

@Composable
private fun TrackerKind.note(): String = when (this) {
    TrackerKind.TOGGLE -> stringResource(Res.string.tracker_kind_toggle_note)
    TrackerKind.COUNT -> stringResource(Res.string.tracker_kind_count_note)
    TrackerKind.VALUE -> stringResource(Res.string.tracker_kind_value_note)
}
