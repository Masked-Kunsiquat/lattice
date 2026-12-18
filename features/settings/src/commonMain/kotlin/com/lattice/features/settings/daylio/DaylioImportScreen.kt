package com.lattice.features.settings.daylio

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.text
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.daylio_attachments_text
import com.lattice.features.settings.resources.daylio_save_attachments
import com.lattice.features.settings.resources.daylio_restart_explainer
import com.lattice.features.settings.resources.daylio_intro
import com.lattice.features.settings.resources.daylio_mapping_error
import com.lattice.features.settings.resources.daylio_entries
import com.lattice.features.settings.resources.daylio_photos
import com.lattice.features.settings.resources.daylio_archived_in_daylio
import com.lattice.features.settings.resources.daylio_same_name
import com.lattice.features.settings.resources.daylio_tracker
import com.lattice.features.settings.resources.daylio_sleep_hours_n
import com.lattice.features.settings.resources.daylio_archived
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.data.daylio.ActivityChoice
import com.lattice.core.data.daylio.ActivityRow
import com.lattice.core.data.daylio.sleepHours
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.features.settings.DocumentActions
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.settings.resources.data_daylio_button
import com.lattice.features.settings.resources.data_import
import com.lattice.features.settings.resources.data_restart
import com.lattice.features.settings.resources.daylio_adding_entries
import com.lattice.features.settings.resources.daylio_attachments_title
import com.lattice.features.settings.resources.daylio_choose
import com.lattice.features.settings.resources.daylio_choose_another
import com.lattice.features.settings.resources.daylio_confirm_title
import com.lattice.features.settings.resources.daylio_context
import com.lattice.features.settings.resources.daylio_done_title
import com.lattice.features.settings.resources.daylio_imported
import com.lattice.features.settings.resources.daylio_mapping_hint
import com.lattice.features.settings.resources.daylio_new_tracker
import com.lattice.features.settings.resources.daylio_place
import com.lattice.features.settings.resources.daylio_reading
import com.lattice.features.settings.resources.daylio_saving_attachments
import com.lattice.features.settings.resources.daylio_set_all
import com.lattice.features.settings.resources.daylio_skip
import com.lattice.features.settings.resources.daylio_sleep_hours
import com.lattice.features.settings.resources.daylio_unavailable
import com.lattice.features.settings.resources.daylio_adding_photos
import com.lattice.features.settings.resources.daylio_others

/** Import from a Daylio backup (reached from the Data screen). */
@Serializable
object DaylioImportDestination

/**
 * Pick a `.daylio` file, map its activities, confirm, import; then offer to save the other
 * attachments, and restart through [onImportCompleted]. Back is held while an import runs and
 * after it is written (the app must restart).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaylioImportScreen(
    documents: DocumentActions?,
    onImportCompleted: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DaylioImportViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val holding = state is DaylioImportState.Importing || state is DaylioImportState.Attachments ||
        state is DaylioImportState.SavingAttachments || state is DaylioImportState.Done
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = holding,
        onBackCompleted = { /* an import is running or written: stay until the restart */ },
    )
    var confirming by rememberSaveable { mutableStateOf(false) }
    val pick: () -> Unit = { documents?.openDocument { read -> viewModel.onFilePicked(read) } }

    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.data_daylio_button),
        onBack = onBack,
        backEnabled = !holding,
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val s = state) {
                DaylioImportState.Idle -> Intro(enabled = documents != null, onPick = { pick() })
                DaylioImportState.Reading -> Working(stringResource(Res.string.daylio_reading), null)
                is DaylioImportState.Failed -> Intro(
                    enabled = documents != null,
                    error = s.message.text(),
                    onPick = { viewModel.reset(); pick() },
                )
                is DaylioImportState.Mapping -> MappingList(
                    state = s,
                    onChoice = viewModel::setChoice,
                    onGroup = viewModel::setGroup,
                    onImport = { confirming = true },
                )
                is DaylioImportState.Importing ->
                    if (s.addingEntries) {
                        Working(stringResource(Res.string.daylio_adding_entries), null)
                    } else {
                        Working(pluralStringResource(Res.plurals.daylio_adding_photos, s.total, s.done, s.total), s.done.toFloat() / s.total)
                    }
                DaylioImportState.SavingAttachments -> Working(stringResource(Res.string.daylio_saving_attachments), null)
                is DaylioImportState.Attachments, is DaylioImportState.Done -> Working(stringResource(Res.string.daylio_imported), 1f)
            }
        }
    }

    val mapping = state as? DaylioImportState.Mapping
    if (confirming && mapping != null) {
        ConfirmDialog(
            title = stringResource(Res.string.daylio_confirm_title),
            text = confirmQuestion(mapping.summary).text(),
            confirmText = stringResource(Res.string.data_import),
            onConfirm = { confirming = false; viewModel.startImport() },
            onDismiss = { confirming = false },
        )
    }

    (state as? DaylioImportState.Attachments)?.let { a ->
        AlertDialog(
            onDismissRequest = { /* Save or Skip: the file may not be readable after the restart */ },
            title = { Text(stringResource(Res.string.daylio_attachments_title)) },
            text = {
                Text(pluralStringResource(Res.plurals.daylio_attachments_text, a.count, a.count))
            },
            confirmButton = {
                TextButton(onClick = { documents?.createInFolder { create -> viewModel.saveAttachments(create) } }) {
                    Text(pluralStringResource(Res.plurals.daylio_save_attachments, a.count, a.count))
                }
            },
            dismissButton = { TextButton(onClick = viewModel::skipAttachments) { Text(stringResource(Res.string.daylio_skip)) } },
        )
    }

    (state as? DaylioImportState.Done)?.let { done ->
        AlertDialog(
            onDismissRequest = { /* must restart: the screens still hold the old journal */ },
            title = { Text(stringResource(Res.string.daylio_done_title)) },
            text = {
                Text(
                    listOfNotNull(done.message.text(), done.attachmentsMessage?.text(), stringResource(Res.string.daylio_restart_explainer))
                        .joinToString("\n\n"),
                )
            },
            confirmButton = { TextButton(onClick = onImportCompleted) { Text(stringResource(Res.string.data_restart)) } },
        )
    }
}

@Composable
private fun Intro(enabled: Boolean, onPick: () -> Unit, error: String? = null) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(Res.string.daylio_intro),
            style = MaterialTheme.typography.bodyMedium,
        )
        error?.let { ErrorCard(it) }
        Button(onClick = onPick, enabled = enabled) { Text(if (error == null) stringResource(Res.string.daylio_choose) else stringResource(Res.string.daylio_choose_another)) }
        if (!enabled) Text(stringResource(Res.string.daylio_unavailable), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ErrorCard(message: String) {
    Card(Modifier.fillMaxWidth()) {
        Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun Working(label: String, progress: Float?) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (progress == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun MappingList(
    state: DaylioImportState.Mapping,
    onChoice: (Long, ActivityChoice) -> Unit,
    onGroup: (Long, ActivityChoice) -> Unit,
    onImport: () -> Unit,
) {
    val byGroup = state.rows.groupBy { it.groupId }
    val trackers = state.existingTrackers
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.error?.let { error ->
            item(key = "error") { ErrorCard(stringResource(Res.string.daylio_mapping_error, error.text())) }
        }
        item {
            val s = state.summary
            Text(
                listOfNotNull(
                    pluralStringResource(Res.plurals.daylio_entries, s.entries, s.entries),
                    pluralStringResource(Res.plurals.daylio_photos, s.photos, s.photos),
                    if (s.others > 0) pluralStringResource(Res.plurals.daylio_others, s.others, s.others) else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(Res.string.daylio_mapping_hint),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        for (group in state.groups) {
            val rows = byGroup[group.id].orEmpty()
            if (rows.isEmpty()) continue
            item(key = "g${group.id}") {
                HorizontalDivider(Modifier.padding(top = 8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(group.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    val sleep = state.sleepAvailable && rows.any { sleepHours(it.name) != null }
                    ChoiceMenu(
                        label = stringResource(Res.string.daylio_set_all),
                        options = groupOptions(sleep),
                        onPick = { onGroup(group.id, it) },
                    )
                }
            }
            items(rows, key = { it.tagId }) { row -> ActivityLine(row, trackers, state.sleepAvailable, onChoice) }
        }
        item {
            Button(onClick = onImport, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(Res.string.data_import)) }
        }
    }
}

@Composable
private fun ActivityLine(
    row: ActivityRow,
    trackers: List<TrackerEntity>,
    sleepAvailable: Boolean,
    onChoice: (Long, ActivityChoice) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(
                    pluralStringResource(Res.plurals.daylio_entries, row.uses, row.uses) +
                        if (row.archived) " · " + stringResource(Res.string.daylio_archived_in_daylio) else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            val hours = if (sleepAvailable) sleepHours(row.name) else null
            ChoiceMenu(
                label = choiceLabel(row.choice, trackers),
                options = rowOptions(trackers, hours),
                onPick = { onChoice(row.tagId, it) },
            )
        }
        val clash = row.clashLabel
        if (clash != null && row.choice == ActivityChoice.NewTracker) {
            Text(
                stringResource(Res.string.daylio_same_name, clash),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun ChoiceMenu(label: String, options: List<Pair<String, ActivityChoice>>, onPick: (ActivityChoice) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(LatticeIcons.ExpandMore, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((text, choice) in options) {
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(choice) })
            }
        }
    }
}

private fun hoursText(h: Double): String = if (h % 1.0 == 0.0) h.toLong().toString() else h.toString()

@Composable
private fun choiceLabel(choice: ActivityChoice, trackers: List<TrackerEntity>): String = when (choice) {
    is ActivityChoice.ExistingTracker -> trackers.firstOrNull { it.id == choice.trackerId }
        ?.let { "${it.emoji} ${it.label}" } ?: stringResource(Res.string.daylio_tracker)
    ActivityChoice.NewTracker -> stringResource(Res.string.daylio_new_tracker)
    is ActivityChoice.SleepHours -> stringResource(Res.string.daylio_sleep_hours_n, hoursText(choice.hours))
    ActivityChoice.Place -> stringResource(Res.string.daylio_place)
    ActivityChoice.Context -> stringResource(Res.string.daylio_context)
    ActivityChoice.Skip -> stringResource(Res.string.daylio_skip)
}

@Composable
private fun rowOptions(trackers: List<TrackerEntity>, sleepHours: Double?): List<Pair<String, ActivityChoice>> = buildList {
    for (t in trackers) {
        add("${t.emoji} ${t.label}" + (if (t.archived) " " + stringResource(Res.string.daylio_archived) else "") to ActivityChoice.ExistingTracker(t.id))
    }
    add(stringResource(Res.string.daylio_new_tracker) to ActivityChoice.NewTracker)
    if (sleepHours != null) add(stringResource(Res.string.daylio_sleep_hours_n, hoursText(sleepHours)) to ActivityChoice.SleepHours(sleepHours))
    add(stringResource(Res.string.daylio_place) to ActivityChoice.Place)
    add(stringResource(Res.string.daylio_context) to ActivityChoice.Context)
    add(stringResource(Res.string.daylio_skip) to ActivityChoice.Skip)
}

@Composable
private fun groupOptions(sleep: Boolean): List<Pair<String, ActivityChoice>> = buildList {
    add(stringResource(Res.string.daylio_new_tracker) to ActivityChoice.NewTracker)
    // Each hour-range row gets its own hours; the group's other rows keep their choice.
    if (sleep) add(stringResource(Res.string.daylio_sleep_hours) to ActivityChoice.SleepHours(0.0))
    add(stringResource(Res.string.daylio_place) to ActivityChoice.Place)
    add(stringResource(Res.string.daylio_context) to ActivityChoice.Context)
    add(stringResource(Res.string.daylio_skip) to ActivityChoice.Skip)
}
