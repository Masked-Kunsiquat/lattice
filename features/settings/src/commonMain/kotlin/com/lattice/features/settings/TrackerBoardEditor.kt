package com.lattice.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.components.CardBottom
import com.lattice.core.ui.components.CardEdge
import com.lattice.core.ui.components.CardTop
import com.lattice.core.ui.components.FoldButton
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.components.TRACKERS_SHOWN
import com.lattice.core.ui.components.cardPart
import com.lattice.core.ui.components.rememberReorderState
import com.lattice.core.ui.components.reorderHandle
import com.lattice.core.ui.components.reorderItem
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.settings_tracker_board
import com.lattice.features.settings.resources.tracker_add
import com.lattice.features.settings.resources.tracker_archived_count
import com.lattice.features.settings.resources.tracker_archived_message
import com.lattice.features.settings.resources.tracker_board_empty
import com.lattice.features.settings.resources.tracker_board_empty_none
import com.lattice.features.settings.resources.tracker_board_hint
import com.lattice.features.settings.resources.tracker_board_title
import com.lattice.features.settings.resources.tracker_edit_action
import com.lattice.features.settings.resources.tracker_kind_count
import com.lattice.features.settings.resources.tracker_kind_toggle
import com.lattice.features.settings.resources.tracker_kind_value
import com.lattice.features.settings.resources.tracker_more_divider
import com.lattice.features.settings.resources.tracker_move_down
import com.lattice.features.settings.resources.tracker_move_up
import com.lattice.features.settings.resources.tracker_off_board_title
import com.lattice.features.settings.resources.tracker_put_on
import com.lattice.features.settings.resources.tracker_restore
import com.lattice.features.settings.resources.tracker_save_failed
import com.lattice.features.settings.resources.tracker_take_off
import com.lattice.features.settings.resources.tracker_undo
import com.lattice.features.settings.trackers.TrackerSheet
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** The tracker board (#169): what the check-in shows and in what order. See [TrackerBoardContent]. */
@Composable
fun TrackerBoardEditor(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TrackerBoardViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    TrackerBoardContent(state, error, viewModel, onBack, modifier)
}

/**
 * Two cards and a fold, drawn as grouped lazy items: "On the check-in" (the board, dragged by its
 * handles into order, with a divider where the check-in's "N more" starts, and ⊖ to take one
 * off), "Not on the check-in" (⊕ puts one on at the end; shown only with rows) and "Archived (N)".
 * A tap on a row opens the editor sheet; archiving there offers Undo.
 */
@Composable
internal fun TrackerBoardContent(
    state: TrackerBoardUiState,
    error: TrackerError?,
    actions: TrackerBoardActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var archivedOpen by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val reorder = rememberReorderState<Long>(listState)
    // A dropped order shows until its own save shows in the stored board, so the rows never jump
    // back meanwhile. An earlier drag's save landing first must not clear a later drag's order.
    var dropped by remember { mutableStateOf<List<Long>?>(null) }
    var droppedSaved by remember { mutableStateOf(false) }
    LaunchedEffect(state.board) {
        if (droppedSaved || dropped == state.board.map { it.id }) dropped = null
    }
    val byId = state.board.associateBy { it.id }
    val storedIds = dropped?.let { order -> order.filter { it in byId } + state.board.map { it.id }.filter { it !in order } }
        ?: state.board.map { it.id }
    // A drag's indices are into the order it started from: when that order changes mid-drag (a ⊖,
    // a save landing or failing), the drag is dropped, and until the effect runs its live order is
    // used only while it holds the same rows (feature review on #183, as #182's categories).
    LaunchedEffect(storedIds) { reorder.cancel() }
    val board = (reorder.order?.takeIf { it.toSet() == storedIds.toSet() } ?: storedIds).mapNotNull { byId[it] }

    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.settings_tracker_board),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    actions.clearError()
                    adding = true
                },
                text = { Text(stringResource(Res.string.tracker_add)) },
                icon = { Icon(LatticeIcons.Add, contentDescription = null) },
                modifier = Modifier.testTag("tracker-add"),
            )
        },
    ) { padding ->
        val moveUp = stringResource(Res.string.tracker_move_up)
        val moveDown = stringResource(Res.string.tracker_move_down)
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(padding).fillMaxSize().testTag("tracker-board-list"),
            contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = Spacing.item, bottom = FAB_CLEARANCE),
        ) {
            if (error == TrackerError.Other && !adding && editingId == null) {
                item(key = "error") {
                    Text(
                        stringResource(Res.string.tracker_save_failed),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = Spacing.item),
                    )
                }
            }
            item(key = "board-top") {
                CardTop(
                    title = stringResource(Res.string.tracker_board_title),
                    hint = pluralStringResource(Res.plurals.tracker_board_hint, TRACKERS_SHOWN, TRACKERS_SHOWN),
                )
            }
            if (board.isEmpty()) {
                item(key = "board-empty") {
                    Text(
                        // "From below" only when there is a card below to put one on from.
                        stringResource(if (state.offBoard.isEmpty()) Res.string.tracker_board_empty_none else Res.string.tracker_board_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().cardPart(CardEdge.Middle).padding(horizontal = Spacing.screen, vertical = Spacing.item),
                    )
                }
            }
            board.forEachIndexed { index, t ->
                // Follows the live order while a drag runs.
                if (index == TRACKERS_SHOWN) {
                    item(key = "more-divider") { MoreDivider(board.size - TRACKERS_SHOWN) }
                }
                // Keyed by id alone: the drag helper swaps these keys within the board.
                item(key = t.id) {
                    TrackerRow(
                        tracker = t,
                        modifier = reorderItem(reorder, t.id),
                        onClick = {
                            actions.clearError()
                            editingId = t.id
                        },
                        moves = listOfNotNull(
                            if (index > 0) {
                                CustomAccessibilityAction(moveUp) {
                                    actions.moveUp(t.id)
                                    true
                                }
                            } else {
                                null
                            },
                            if (index < board.lastIndex) {
                                CustomAccessibilityAction(moveDown) {
                                    actions.moveDown(t.id)
                                    true
                                }
                            } else {
                                null
                            },
                        ),
                    ) {
                        IconButton(onClick = { actions.setOnBoard(t.id, false) }) {
                            Icon(
                                LatticeIcons.CircleMinus,
                                contentDescription = stringResource(Res.string.tracker_take_off, t.label),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        // Decorative for TalkBack: the row's Move up and Move down actions do its job.
                        Box(
                            Modifier.size(HANDLE)
                                .reorderHandle(reorder, t.id, storedIds) { move ->
                                    // One save per drag, on release, with the board's ids in their new order;
                                    // only if the move still fits the order shown.
                                    if (storedIds.getOrNull(move.from) == move.key && move.to in storedIds.indices) {
                                        val ids = storedIds.toMutableList().apply { add(move.to, removeAt(move.from)) }
                                        dropped = ids
                                        droppedSaved = false
                                        // A failed save shows the stored order again.
                                        actions.reorder(ids) { saved ->
                                            // Compared by identity: only this drag's own save settles it.
                                            if (dropped === ids) {
                                                if (saved) droppedSaved = true else dropped = null
                                            }
                                        }
                                    }
                                }
                                .testTag("tracker-handle-${t.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(LatticeIcons.DragHandle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item(key = "board-bottom") { CardBottom() }
            if (state.offBoard.isNotEmpty()) {
                item(key = "off-top") { CardTop(title = stringResource(Res.string.tracker_off_board_title), modifier = Modifier.padding(top = Spacing.screen)) }
                state.offBoard.forEach { t ->
                    item(key = "off-${t.id}") {
                        TrackerRow(tracker = t, onClick = {
                            actions.clearError()
                            editingId = t.id
                        }) {
                            IconButton(onClick = { actions.setOnBoard(t.id, true) }) {
                                Icon(
                                    LatticeIcons.CirclePlus,
                                    contentDescription = stringResource(Res.string.tracker_put_on, t.label),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                item(key = "off-bottom") { CardBottom() }
            }
            archivedSection(state.archived, archivedOpen, onToggle = { archivedOpen = !archivedOpen }, actions = actions, onEdit = {
                actions.clearError()
                editingId =
                    it
            })
        }
    }

    if (adding) {
        TrackerSheet(
            initial = null,
            error = error,
            onChange = actions::clearError,
            onSave = { draft -> actions.add(draft) { adding = false } },
            onArchive = {},
            onRestore = {},
            onDismiss = { adding = false },
        )
    }
    val editing = editingId?.let { id -> (state.board + state.offBoard + state.archived).firstOrNull { it.id == id } }
    if (editing != null) {
        TrackerSheet(
            initial = editing,
            error = error,
            onChange = actions::clearError,
            onSave = { draft -> actions.edit(editing.id, draft) { editingId = null } },
            onArchive = {
                // Only once it is saved: a failed archive keeps the sheet open with its error.
                actions.archive(editing.id, true) {
                    if (editingId == editing.id) editingId = null
                    // It vanishes into a closed fold, so say where it went and offer the way back.
                    scope.launch {
                        // A newer archive replaces the last one's message instead of waiting behind it.
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar(
                            message = getString(Res.string.tracker_archived_message, editing.label),
                            actionLabel = getString(Res.string.tracker_undo),
                            duration = SnackbarDuration.Long,
                        )
                        if (result == SnackbarResult.ActionPerformed) actions.archive(editing.id, false)
                    }
                }
            },
            onRestore = { actions.archive(editing.id, false) { if (editingId == editing.id) editingId = null } },
            onDismiss = { editingId = null },
        )
    }
}

private fun LazyListScope.archivedSection(
    archived: List<TrackerEntity>,
    open: Boolean,
    onToggle: () -> Unit,
    actions: TrackerBoardActions,
    onEdit: (Long) -> Unit,
) {
    if (archived.isEmpty()) return
    item(key = "archived-header") {
        FoldButton(
            pluralStringResource(Res.plurals.tracker_archived_count, archived.size, archived.size),
            open = open,
            onToggle = onToggle,
            modifier = Modifier.padding(top = Spacing.item),
        )
    }
    if (!open) return
    item(key = "archived-top") { CardTop(title = null) }
    archived.forEach { t ->
        item(key = "archived-${t.id}") {
            TrackerRow(tracker = t, onClick = { onEdit(t.id) }) {
                TextButton(onClick = { actions.archive(t.id, false) }) { Text(stringResource(Res.string.tracker_restore)) }
            }
        }
    }
    item(key = "archived-bottom") { CardBottom() }
}

/**
 * One tracker as a card's middle part: its emoji in a small tile, the name over "#tag · kind
 * (unit)", then [trailing]. The whole row is one tap (the editor) carrying [moves] for TalkBack;
 * the text takes only the width the controls leave, so large text wraps instead of pushing them out.
 */
@Composable
private fun TrackerRow(
    tracker: TrackerEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    moves: List<CustomAccessibilityAction> = emptyList(),
    trailing: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .cardPart(CardEdge.Middle)
            .clickable(onClickLabel = stringResource(Res.string.tracker_edit_action), onClick = onClick)
            .semantics { if (moves.isNotEmpty()) customActions = moves }
            .padding(start = Spacing.screen, end = Spacing.tight, top = Spacing.tight, bottom = Spacing.tight)
            .testTag("tracker-row-${tracker.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
    ) {
        Box(
            Modifier.size(EMOJI_TILE).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(Spacing.item + Spacing.tight))
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            Text(tracker.emoji, style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f)) {
            Text(tracker.label, style = MaterialTheme.typography.titleMedium)
            Text(
                buildString {
                    append("#").append(tracker.tag).append(" · ").append(tracker.kind.label())
                    tracker.unit?.let { append(" (").append(it).append(")") }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing()
    }
}

/** Where the check-in's "N more" starts: a dashed line either side of 'under "N more"'. */
@Composable
private fun MoreDivider(more: Int) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val dashed = Modifier.height(1.dp).drawBehind {
        drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = size.height, pathEffect = PathEffect.dashPathEffect(floatArrayOf(DASH, DASH)))
    }
    Row(
        Modifier.fillMaxWidth().cardPart(CardEdge.Middle).padding(horizontal = Spacing.screen, vertical = Spacing.tight).testTag("tracker-more-divider"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
    ) {
        Spacer(Modifier.weight(1f).then(dashed))
        Text(
            pluralStringResource(Res.plurals.tracker_more_divider, more, more),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f).then(dashed))
    }
}

private val EMOJI_TILE = 40.dp
private val HANDLE = 48.dp
private val FAB_CLEARANCE = 96.dp
private const val DASH = 8f

@Composable
private fun TrackerKind.label(): String = when (this) {
    TrackerKind.TOGGLE -> stringResource(Res.string.tracker_kind_toggle)
    TrackerKind.COUNT -> stringResource(Res.string.tracker_kind_count)
    TrackerKind.VALUE -> stringResource(Res.string.tracker_kind_value)
}
