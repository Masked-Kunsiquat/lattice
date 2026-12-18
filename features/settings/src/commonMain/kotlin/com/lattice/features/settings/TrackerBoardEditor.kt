package com.lattice.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.features.settings.resources.tracker_move_down
import com.lattice.features.settings.resources.tracker_move_up
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.cancel
import com.lattice.features.settings.resources.save
import com.lattice.features.settings.resources.settings_tracker_board
import com.lattice.features.settings.resources.tracker_add
import com.lattice.features.settings.resources.tracker_archive
import com.lattice.features.settings.resources.tracker_edit
import com.lattice.features.settings.resources.tracker_edit_title
import com.lattice.features.settings.resources.tracker_emoji
import com.lattice.features.settings.resources.tracker_error_label
import com.lattice.features.settings.resources.tracker_error_other
import com.lattice.features.settings.resources.tracker_error_tag
import com.lattice.features.settings.resources.tracker_error_tag_taken
import com.lattice.features.settings.resources.tracker_kind_count
import com.lattice.features.settings.resources.tracker_kind_toggle
import com.lattice.features.settings.resources.tracker_kind_value
import com.lattice.features.settings.resources.tracker_label
import com.lattice.features.settings.resources.tracker_on_board_switch
import com.lattice.features.settings.resources.tracker_restore
import com.lattice.features.settings.resources.tracker_save_failed
import com.lattice.features.settings.resources.tracker_tag
import com.lattice.features.settings.resources.tracker_unit
import com.lattice.features.settings.resources.tracker_board_hint
import com.lattice.features.settings.resources.tracker_on_board
import com.lattice.features.settings.resources.tracker_off_board
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.settings.resources.tracker_archived_count
import org.jetbrains.compose.resources.pluralStringResource

/** The tracker board editor: order with up/down, edit, archive and restore, and add. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackerBoardEditor(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TrackerBoardViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var archivedOpen by rememberSaveable { mutableStateOf(false) }

    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.settings_tracker_board),
        onBack = onBack,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { viewModel.clearError(); adding = true },
                text = { Text(stringResource(Res.string.tracker_add)) },
                icon = { Icon(LatticeIcons.Add, contentDescription = null) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 96.dp),
        ) {
            item(key = "hint") {
                Text(
                    stringResource(Res.string.tracker_board_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (error == TrackerError.Other && !adding && editingId == null) {
                item(key = "error") {
                    Text(stringResource(Res.string.tracker_save_failed), color = MaterialTheme.colorScheme.error)
                }
            }
            itemsIndexed(state.active, key = { _, t -> t.id }) { index, t ->
                TrackerRow(
                    tracker = t,
                    canMoveUp = index > 0,
                    canMoveDown = index < state.active.lastIndex,
                    onUp = { viewModel.moveUp(t.id) },
                    onDown = { viewModel.moveDown(t.id) },
                    onEdit = { viewModel.clearError(); editingId = t.id },
                    trailingLabel = stringResource(Res.string.tracker_archive),
                    onTrailing = { viewModel.archive(t.id) },
                )
            }
            if (state.archived.isNotEmpty()) {
                item(key = "archived-header") {
                    TextButton(onClick = { archivedOpen = !archivedOpen }) {
                        Icon(if (archivedOpen) LatticeIcons.ExpandMore else LatticeIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(pluralStringResource(Res.plurals.tracker_archived_count, state.archived.size, state.archived.size))
                    }
                }
                if (archivedOpen) {
                    items(state.archived, key = { it.id }) { t ->
                        TrackerRow(
                            tracker = t,
                            canMoveUp = false,
                            canMoveDown = false,
                            onUp = {},
                            onDown = {},
                            onEdit = { viewModel.clearError(); editingId = t.id },
                            trailingLabel = stringResource(Res.string.tracker_restore),
                            onTrailing = { viewModel.archive(t.id, archived = false) },
                            showMoves = false,
                        )
                    }
                }
            }
        }
    }

    if (adding) {
        TrackerEditDialog(
            title = stringResource(Res.string.tracker_add),
            initial = null,
            error = error,
            onChange = viewModel::clearError,
            onSave = { draft -> viewModel.add(draft) { adding = false } },
            onDismiss = { adding = false },
        )
    }
    val editing = editingId?.let { id -> (state.active + state.archived).firstOrNull { it.id == id } }
    if (editing != null) {
        TrackerEditDialog(
            title = stringResource(Res.string.tracker_edit_title),
            initial = editing,
            error = error,
            onChange = viewModel::clearError,
            onSave = { d -> viewModel.edit(editing.id, d.label, d.emoji, d.kind, d.unit, d.onBoard) { editingId = null } },
            onDismiss = { editingId = null },
        )
    }
}

@Composable
internal fun TrackerRow(
    tracker: TrackerEntity,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onEdit: () -> Unit,
    trailingLabel: String,
    onTrailing: () -> Unit,
    showMoves: Boolean = true,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(tracker.emoji, style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(40.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(tracker.label, style = MaterialTheme.typography.titleMedium)
                val kind = tracker.kind.label()
                val board = if (tracker.onBoard) stringResource(Res.string.tracker_on_board) else stringResource(Res.string.tracker_off_board)
                Text(
                    buildString {
                        append("#").append(tracker.tag).append(" · ").append(kind)
                        tracker.unit?.let { append(" (").append(it).append(")") }
                        if (!tracker.archived) append(" · ").append(board)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (showMoves) {
                IconButton(onClick = onUp, enabled = canMoveUp) { Icon(LatticeIcons.MoveUp, contentDescription = stringResource(Res.string.tracker_move_up)) }
                IconButton(onClick = onDown, enabled = canMoveDown) { Icon(LatticeIcons.MoveDown, contentDescription = stringResource(Res.string.tracker_move_down)) }
            }
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onEdit) { Text(stringResource(Res.string.tracker_edit)) }
            TextButton(onClick = onTrailing) { Text(trailingLabel) }
        }
        HorizontalDivider()
    }
}

@Composable
private fun TrackerKind.label(): String = when (this) {
    TrackerKind.TOGGLE -> stringResource(Res.string.tracker_kind_toggle)
    TrackerKind.COUNT -> stringResource(Res.string.tracker_kind_count)
    TrackerKind.VALUE -> stringResource(Res.string.tracker_kind_value)
}

@Composable
private fun TrackerError.message(): String = when (this) {
    TrackerError.InvalidTag -> stringResource(Res.string.tracker_error_tag)
    TrackerError.TagTaken -> stringResource(Res.string.tracker_error_tag_taken)
    TrackerError.BlankLabel -> stringResource(Res.string.tracker_error_label)
    TrackerError.Other -> stringResource(Res.string.tracker_error_other)
}

/** Add ([initial] null) or edit a tracker. The tag can only be set when adding. */
@Composable
private fun TrackerEditDialog(
    title: String,
    initial: TrackerEntity?,
    error: TrackerError?,
    onChange: () -> Unit,
    onSave: (TrackerDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    var tag by rememberSaveable { mutableStateOf(initial?.tag.orEmpty()) }
    var label by rememberSaveable { mutableStateOf(initial?.label.orEmpty()) }
    var emoji by rememberSaveable { mutableStateOf(initial?.emoji ?: "⭐") }
    var kind by rememberSaveable { mutableStateOf(initial?.kind ?: TrackerKind.TOGGLE) }
    var unit by rememberSaveable { mutableStateOf(initial?.unit.orEmpty()) }
    var onBoard by rememberSaveable { mutableStateOf(initial?.onBoard ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = tag,
                    onValueChange = { tag = it; onChange() },
                    label = { Text(stringResource(Res.string.tracker_tag)) },
                    prefix = { Text("#") },
                    enabled = initial == null,
                    singleLine = true,
                    isError = error == TrackerError.InvalidTag || error == TrackerError.TagTaken,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it; onChange() },
                    label = { Text(stringResource(Res.string.tracker_label)) },
                    singleLine = true,
                    isError = error == TrackerError.BlankLabel,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { emoji = it.take(16); onChange() },
                    label = { Text(stringResource(Res.string.tracker_emoji)) },
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerKind.entries.forEach { k ->
                        FilterChip(selected = kind == k, onClick = { kind = k; onChange() }, label = { Text(k.label()) })
                    }
                }
                OutlinedTextField(
                    value = unit,
                    onValueChange = { unit = it; onChange() },
                    label = { Text(stringResource(Res.string.tracker_unit)) },
                    singleLine = true,
                    enabled = kind != TrackerKind.TOGGLE,
                )
                // One toggleable row: the label and the switch are a single accessibility node.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = onBoard, role = Role.Switch, onValueChange = { onBoard = it })
                        .testTag("on-board-switch"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.tracker_on_board_switch), modifier = Modifier.weight(1f))
                    Switch(checked = onBoard, onCheckedChange = null)
                }
                error?.let { Text(it.message(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(TrackerDraft(tag, label, emoji, kind, unit, onBoard)) }) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
