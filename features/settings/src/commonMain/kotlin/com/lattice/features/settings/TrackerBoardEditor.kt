package com.lattice.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import org.koin.compose.viewmodel.koinViewModel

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

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Tracker board") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { viewModel.clearError(); adding = true },
                text = { Text("Add tracker") },
                icon = { Text("+") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 96.dp),
        ) {
            item(key = "hint") {
                Text(
                    "Trackers marked \"on board\" appear on the check-in screen, in this order.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (error == TrackerError.Other && !adding && editingId == null) {
                item(key = "error") {
                    Text("Could not save the change. Try again.", color = MaterialTheme.colorScheme.error)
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
                    trailingLabel = "Archive",
                    onTrailing = { viewModel.archive(t.id) },
                )
            }
            if (state.archived.isNotEmpty()) {
                item(key = "archived-header") {
                    TextButton(onClick = { archivedOpen = !archivedOpen }) {
                        Text((if (archivedOpen) "▾ " else "▸ ") + "Archived (${state.archived.size})")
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
                            trailingLabel = "Restore",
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
            title = "Add tracker",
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
            title = "Edit tracker",
            initial = editing,
            error = error,
            onChange = viewModel::clearError,
            onSave = { d -> viewModel.edit(editing.id, d.label, d.emoji, d.kind, d.unit, d.onBoard) { editingId = null } },
            onDismiss = { editingId = null },
        )
    }
}

@Composable
private fun TrackerRow(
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
                Text(
                    buildString {
                        append("#").append(tracker.tag).append(" · ").append(tracker.kind.label())
                        tracker.unit?.let { append(" (").append(it).append(")") }
                        if (!tracker.archived) append(if (tracker.onBoard) " · on board" else " · off board")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (showMoves) {
                TextButton(onClick = onUp, enabled = canMoveUp) { Text("↑") }
                TextButton(onClick = onDown, enabled = canMoveDown) { Text("↓") }
            }
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onEdit) { Text("Edit") }
            TextButton(onClick = onTrailing) { Text(trailingLabel) }
        }
        HorizontalDivider()
    }
}

private fun TrackerKind.label(): String = when (this) {
    TrackerKind.TOGGLE -> "toggle"
    TrackerKind.COUNT -> "count"
    TrackerKind.VALUE -> "value"
}

private fun TrackerError.message(): String = when (this) {
    TrackerError.InvalidTag -> "Use letters, digits and _ only."
    TrackerError.TagTaken -> "That tag is already used by another tracker."
    TrackerError.BlankLabel -> "Enter a label."
    TrackerError.Other -> "Could not save. Try again."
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
                    label = { Text("Tag") },
                    prefix = { Text("#") },
                    enabled = initial == null,
                    singleLine = true,
                    isError = error == TrackerError.InvalidTag || error == TrackerError.TagTaken,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it; onChange() },
                    label = { Text("Label") },
                    singleLine = true,
                    isError = error == TrackerError.BlankLabel,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { emoji = it.take(16); onChange() },
                    label = { Text("Emoji") },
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
                    label = { Text("Unit (optional)") },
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
                    Text("On board", modifier = Modifier.weight(1f))
                    Switch(checked = onBoard, onCheckedChange = null)
                }
                error?.let { Text(it.message(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(TrackerDraft(tag, label, emoji, kind, unit, onBoard)) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
