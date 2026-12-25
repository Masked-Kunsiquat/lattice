package com.lattice.features.settings.trackers

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.components.TrackerTile
import com.lattice.core.ui.components.trackerTileDetail
import com.lattice.core.ui.components.trackerTileLabel
import com.lattice.core.ui.icons.LatticeIcons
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
import com.lattice.features.settings.resources.tracker_emoji_change
import com.lattice.features.settings.resources.tracker_emoji_choose
import com.lattice.features.settings.resources.tracker_emoji_close
import com.lattice.features.settings.resources.tracker_emoji_is
import com.lattice.features.settings.resources.tracker_emoji_none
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
    emojiPicker: EmojiPicker? = platformEmojiPicker(),
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        TrackerSheetContent(initial, error, onChange, onSave, onArchive, onRestore, onCancel = onDismiss, emojiPicker = emojiPicker)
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
    emojiPicker: EmojiPicker? = platformEmojiPicker(),
) {
    val adding = initial == null
    // Keyed to the tracker, so the form never carries one tracker's edits into another's.
    var tag by rememberSaveable(initial?.id) { mutableStateOf(initial?.tag.orEmpty()) }
    var label by rememberSaveable(initial?.id) { mutableStateOf(initial?.label.orEmpty()) }
    var emoji by rememberSaveable(initial?.id) { mutableStateOf(initial?.emoji ?: "⭐") }
    var kind by rememberSaveable(initial?.id) { mutableStateOf(initial?.kind ?: TrackerKind.TOGGLE) }
    var unit by rememberSaveable(initial?.id) { mutableStateOf(initial?.unit.orEmpty()) }
    var onBoard by rememberSaveable(initial?.id) { mutableStateOf(initial?.onBoard ?: true) }
    var picking by rememberSaveable(initial?.id) { mutableStateOf(false) }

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
            if (emojiPicker == null) {
                OutlinedTextField(
                    value = emoji,
                    onValueChange = {
                        emoji = it.take(16)
                        onChange()
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
                    modifier = Modifier.width(EMOJI_BOX).semantics { contentDescription = emojiDescription }.testTag("tracker-emoji"),
                )
            } else {
                EmojiButton(emoji, onClick = { picking = true })
            }
            OutlinedTextField(
                value = label,
                onValueChange = {
                    label = it
                    onChange()
                },
                label = { Text(stringResource(Res.string.tracker_label)) },
                singleLine = true,
                isError = error == TrackerError.BlankLabel,
                supportingText = if (error == TrackerError.BlankLabel) {
                    { Text(stringResource(Res.string.tracker_error_label)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f).testTag("tracker-name"),
            )
        }
        val tagError = error == TrackerError.InvalidTag || error == TrackerError.TagTaken
        OutlinedTextField(
            value = tag,
            onValueChange = {
                tag = it
                onChange()
            },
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
        KindChoice(kind) { k ->
            kind = k
            // A toggle has no unit: switching to one drops it, as saving would.
            if (k == TrackerKind.TOGGLE) unit = ""
            onChange()
        }
        Text(kind.note(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (kind != TrackerKind.TOGGLE) {
            OutlinedTextField(
                value = unit,
                onValueChange = {
                    unit = it
                    onChange()
                },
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

    if (picking && emojiPicker != null) {
        EmojiPickerSheet(
            picker = emojiPicker,
            onPick = {
                emoji = it
                picking = false
                onChange()
            },
            onClose = { picking = false },
        )
    }
}

private val EMOJI_BOX = 72.dp
private val EMOJI_BUTTON_MIN = 56.dp

/** An emoji typed before the picker can be a word: it is cut here, so the name keeps its room. */
private val EMOJI_BUTTON_MAX = 120.dp

/** A blank emoji shows this, faintly, so the button still has something to tap. */
private const val BLANK_EMOJI = "⭐"
private const val BLANK_EMOJI_ALPHA = 0.4f
private const val PICKER_HEIGHT_FRACTION = 0.6f
private val PICKER_MIN_HEIGHT = 240.dp

/** The emoji as a button: at least 56 dp, growing with the text, outlined like the field beside it. */
@Composable
private fun EmojiButton(emoji: String, onClick: () -> Unit) {
    val description = if (emoji.isBlank()) stringResource(Res.string.tracker_emoji_none) else stringResource(Res.string.tracker_emoji_is, emoji)
    val change = stringResource(Res.string.tracker_emoji_change)
    val shape = OutlinedTextFieldDefaults.shape
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            // The name's outline starts this far down, under its label.
            .padding(top = Spacing.item)
            .widthIn(max = EMOJI_BUTTON_MAX)
            .defaultMinSize(EMOJI_BUTTON_MIN, EMOJI_BUTTON_MIN)
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .clickable(onClickLabel = change, role = Role.Button, onClick = onClick)
            .padding(Spacing.item)
            .semantics { contentDescription = description }
            .testTag("tracker-emoji"),
    ) {
        Text(
            text = emoji.ifBlank { BLANK_EMOJI },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (emoji.isBlank()) Modifier.alpha(BLANK_EMOJI_ALPHA) else Modifier,
        )
    }
}

/**
 * The picker in a sheet of its own. Its gestures are off, so scrolling the emoji never drags the
 * sheet; it closes with the Close button, Back or a tap outside.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmojiPickerSheet(picker: EmojiPicker, onPick: (String) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false,
        // Nothing to drag, so no handle.
        dragHandle = null,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = Spacing.item),
        ) {
            Text(
                stringResource(Res.string.tracker_emoji_choose),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose) {
                Icon(LatticeIcons.Close, contentDescription = stringResource(Res.string.tracker_emoji_close))
            }
        }
        picker.Show(
            onPick = onPick,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(PICKER_HEIGHT_FRACTION).heightIn(min = PICKER_MIN_HEIGHT).testTag("emoji-picker"),
        )
    }
}

/**
 * The three kinds as a segmented row; when a label would not fit on one line, as a column, one
 * option to a row.
 */
@Composable
private fun KindChoice(kind: TrackerKind, onPick: (TrackerKind) -> Unit) {
    // Decided by measuring the row; asked again when the text size or the width changes.
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        var stacked by remember(density, maxWidth) { mutableStateOf(false) }
        if (stacked) {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                TrackerKind.entries.forEach { k ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = EMOJI_BUTTON_MIN)
                            .selectable(selected = kind == k, role = Role.RadioButton, onClick = { onPick(k) }),
                    ) {
                        RadioButton(selected = kind == k, onClick = null)
                        Spacer(Modifier.width(Spacing.item))
                        Text(k.title())
                    }
                }
            }
        } else {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                TrackerKind.entries.forEachIndexed { index, k ->
                    SegmentedButton(
                        selected = kind == k,
                        onClick = { onPick(k) },
                        shape = SegmentedButtonDefaults.itemShape(index, TrackerKind.entries.size),
                        label = {
                            Text(k.title(), maxLines = 1, onTextLayout = { if (it.hasVisualOverflow || it.lineCount > 1) stacked = true })
                        },
                    )
                }
            }
        }
    }
}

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
