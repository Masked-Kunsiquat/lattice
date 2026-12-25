package com.lattice.features.settings.daylio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.data.daylio.ActivityChoice
import com.lattice.core.data.daylio.ActivityRow
import com.lattice.core.data.daylio.DaylioTagGroup
import com.lattice.core.data.daylio.sleepHours
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.PinnedSaveBar
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.components.StatusLine
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.DocumentActions
import com.lattice.features.settings.announced
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.data_daylio_button
import com.lattice.features.settings.resources.data_import
import com.lattice.features.settings.resources.data_restart
import com.lattice.features.settings.resources.daylio_adding_entries
import com.lattice.features.settings.resources.daylio_adding_photos
import com.lattice.features.settings.resources.daylio_archived
import com.lattice.features.settings.resources.daylio_archived_in_daylio
import com.lattice.features.settings.resources.daylio_attachments_text
import com.lattice.features.settings.resources.daylio_attachments_title
import com.lattice.features.settings.resources.daylio_choose
import com.lattice.features.settings.resources.daylio_choose_another
import com.lattice.features.settings.resources.daylio_confirm_title
import com.lattice.features.settings.resources.daylio_context
import com.lattice.features.settings.resources.daylio_done_title
import com.lattice.features.settings.resources.daylio_entries
import com.lattice.features.settings.resources.daylio_import_entries
import com.lattice.features.settings.resources.daylio_imported
import com.lattice.features.settings.resources.daylio_intro
import com.lattice.features.settings.resources.daylio_mapping_error
import com.lattice.features.settings.resources.daylio_mapping_hint
import com.lattice.features.settings.resources.daylio_new_tracker
import com.lattice.features.settings.resources.daylio_others
import com.lattice.features.settings.resources.daylio_photos
import com.lattice.features.settings.resources.daylio_place
import com.lattice.features.settings.resources.daylio_reading
import com.lattice.features.settings.resources.daylio_restart_explainer
import com.lattice.features.settings.resources.daylio_same_name
import com.lattice.features.settings.resources.daylio_save_attachments
import com.lattice.features.settings.resources.daylio_saving_attachments
import com.lattice.features.settings.resources.daylio_set_all
import com.lattice.features.settings.resources.daylio_skip
import com.lattice.features.settings.resources.daylio_sleep_hours
import com.lattice.features.settings.resources.daylio_sleep_hours_n
import com.lattice.features.settings.resources.daylio_step_file
import com.lattice.features.settings.resources.daylio_step_import
import com.lattice.features.settings.resources.daylio_step_match
import com.lattice.features.settings.resources.daylio_step_of
import com.lattice.features.settings.resources.daylio_tracker
import com.lattice.features.settings.resources.daylio_unavailable
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Import from a Daylio backup (reached from the Data screen). */
@Serializable
object DaylioImportDestination

/** What the Daylio import's controls do; [DaylioImportScreen] builds it from its view model and the pickers. */
class DaylioActions(
    val onPick: () -> Unit,
    val onChoice: (Long, ActivityChoice) -> Unit,
    val onGroup: (Long, ActivityChoice) -> Unit,
    val onStartImport: () -> Unit,
    val onSaveAttachments: () -> Unit,
    val onSkipAttachments: () -> Unit,
    val onSaveRefusedAttachments: () -> Unit,
    val onImportCompleted: () -> Unit,
    val onBack: () -> Unit,
)

/**
 * Pick a `.daylio` file, map its activities, confirm, import; then offer to save the other
 * attachments, and restart through [onImportCompleted]. Back is held while an import runs and
 * after it is written (the app must restart).
 */
@Composable
fun DaylioImportScreen(
    documents: DocumentActions?,
    onImportCompleted: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DaylioImportViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DaylioImportContent(
        state = state,
        available = documents != null,
        actions = DaylioActions(
            // No reset first: a cancelled picker keeps the refusal and its attachments offer, and a
            // file picked replaces them (onFilePicked does that, and refuses while they save).
            onPick = { documents?.openDocument { read -> viewModel.onFilePicked(read) } },
            onChoice = viewModel::setChoice,
            onGroup = viewModel::setGroup,
            onStartImport = viewModel::startImport,
            onSaveAttachments = { documents?.createInFolder { _, create -> viewModel.saveAttachments(create) } },
            onSkipAttachments = viewModel::skipAttachments,
            onSaveRefusedAttachments = { documents?.createInFolder { folder, create -> viewModel.saveRefusedAttachments(folder, create) } },
            onImportCompleted = onImportCompleted,
            onBack = onBack,
        ),
        modifier = modifier,
    )
}

/** Which of the three steps (File, Match, Import) [this] belongs to. */
internal fun DaylioImportState.step(): Int = when (this) {
    DaylioImportState.Idle, DaylioImportState.Reading, is DaylioImportState.Failed -> 1
    is DaylioImportState.Mapping -> 2
    is DaylioImportState.Importing, DaylioImportState.SavingAttachments, is DaylioImportState.Attachments, is DaylioImportState.Done -> 3
}

/**
 * The Daylio import (#171): a step indicator, then the file card (and, for a backup already in the
 * journal, its other attachments, #102), the mapping cards with Import pinned at the bottom, or the
 * import's progress. The confirmation, the attachments dialog and the done dialog are unchanged.
 */
@Composable
internal fun DaylioImportContent(
    state: DaylioImportState,
    available: Boolean,
    actions: DaylioActions,
    modifier: Modifier = Modifier,
) {
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = state.holdsBack,
        onBackCompleted = { /* an import is running or written: stay until the restart */ },
    )
    var confirming by rememberSaveable { mutableStateOf(false) }

    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.data_daylio_button),
        onBack = actions.onBack,
        backEnabled = !state.holdsBack,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            StepIndicator(state.step())
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (val s = state) {
                    DaylioImportState.Idle, DaylioImportState.Reading, is DaylioImportState.Failed -> FileStep(s, available, actions)
                    is DaylioImportState.Mapping -> MappingList(s, actions.onChoice, actions.onGroup)
                    else -> ImportStep(s)
                }
            }
            (state as? DaylioImportState.Mapping)?.let { m ->
                PinnedSaveBar(
                    saveText = pluralStringResource(Res.plurals.daylio_import_entries, m.summary.entries, m.summary.entries),
                    enabled = true,
                    onSave = { confirming = true },
                    saveModifier = Modifier.testTag("daylio-import"),
                )
            }
        }
    }

    val mapping = state as? DaylioImportState.Mapping
    if (confirming && mapping != null) {
        ConfirmDialog(
            title = stringResource(Res.string.daylio_confirm_title),
            text = confirmQuestion(mapping.summary).text(),
            confirmText = stringResource(Res.string.data_import),
            onConfirm = {
                confirming = false
                actions.onStartImport()
            },
            onDismiss = { confirming = false },
        )
    }

    (state as? DaylioImportState.Attachments)?.let { a ->
        AlertDialog(
            onDismissRequest = { /* Save or Skip: the file may not be readable after the restart */ },
            title = { Text(stringResource(Res.string.daylio_attachments_title)) },
            text = { Text(pluralStringResource(Res.plurals.daylio_attachments_text, a.count, a.count)) },
            confirmButton = {
                TextButton(onClick = actions.onSaveAttachments) {
                    Text(pluralStringResource(Res.plurals.daylio_save_attachments, a.count, a.count))
                }
            },
            dismissButton = { TextButton(onClick = actions.onSkipAttachments) { Text(stringResource(Res.string.daylio_skip)) } },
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
            confirmButton = { TextButton(onClick = actions.onImportCompleted) { Text(stringResource(Res.string.data_restart)) } },
        )
    }
}

/** "1 File  2 Match  3 Import", the [current] one in the accent colour and bold; read as "Step N of 3". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepIndicator(current: Int) {
    val labels = listOf(Res.string.daylio_step_file, Res.string.daylio_step_match, Res.string.daylio_step_import)
    val description = stringResource(Res.string.daylio_step_of, current, labels.size)
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.tight)
            .testTag("daylio-steps").clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(Spacing.screen, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Spacing.tight),
    ) {
        labels.forEachIndexed { i, label ->
            val n = i + 1
            val on = n == current
            val colour = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            val weight = if (on) FontWeight.Bold else null
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                val dot = Modifier.sizeIn(minWidth = StepDot, minHeight = StepDot).clip(CircleShape)
                Box(
                    if (on) dot.background(colour) else dot.border(1.dp, colour, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        n.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = weight,
                        color = if (on) MaterialTheme.colorScheme.onPrimary else colour,
                        modifier = Modifier.padding(horizontal = Spacing.tight),
                    )
                }
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge, fontWeight = weight, color = colour)
            }
        }
    }
}

private val StepDot = 20.dp

/** The widest a choice menu grows, so an activity's name always keeps room beside it. */
private val MenuMaxWidth = 180.dp

/**
 * Step 1: the intro and "Choose Daylio backup", a refusal as a problem line with "Choose another
 * file", or "Reading the backup…". A backup refused as already imported that holds other
 * attachments offers to save them (#102).
 */
@Composable
private fun FileStep(state: DaylioImportState, available: Boolean, actions: DaylioActions) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.screen),
    ) {
        SectionCard(title = stringResource(Res.string.data_daylio_button)) {
            Muted(stringResource(Res.string.daylio_intro))
            when (state) {
                DaylioImportState.Reading -> {
                    StatusLine(StatusKind.Working, stringResource(Res.string.daylio_reading))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }

                is DaylioImportState.Failed -> {
                    StatusLine(StatusKind.Problem, state.message.text(), Modifier.testTag("daylio-refusal").announced())
                    Button(onClick = actions.onPick, enabled = available && !state.savingOthers) {
                        Text(stringResource(Res.string.daylio_choose_another))
                    }
                }

                else -> Button(onClick = actions.onPick, enabled = available) { Text(stringResource(Res.string.daylio_choose)) }
            }
            if (!available) Muted(stringResource(Res.string.daylio_unavailable))
        }
        (state as? DaylioImportState.Failed)?.takeIf { it.others > 0 }?.let { failed ->
            SectionCard(title = stringResource(Res.string.daylio_attachments_title), modifier = Modifier.testTag("daylio-refused-others")) {
                Muted(pluralStringResource(Res.plurals.daylio_attachments_text, failed.others, failed.others))
                if (failed.savingOthers) {
                    StatusLine(StatusKind.Working, stringResource(Res.string.daylio_saving_attachments))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                failed.othersResult?.let { result ->
                    StatusLine(if (result.saved) StatusKind.Good else StatusKind.Problem, result.text.text(), Modifier.announced())
                }
                // Saved once is enough; a failed save can be tried again.
                if (failed.othersResult?.saved != true) {
                    OutlinedButton(onClick = actions.onSaveRefusedAttachments, enabled = available && !failed.savingOthers) {
                        Text(pluralStringResource(Res.plurals.daylio_save_attachments, failed.others, failed.others))
                    }
                }
            }
        }
    }
}

/** Step 3: the import's progress, then "Imported."; the dialogs appear over it. */
@Composable
private fun ImportStep(state: DaylioImportState) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen)) {
        SectionCard(title = null, modifier = Modifier.testTag("daylio-progress")) {
            when (state) {
                is DaylioImportState.Importing ->
                    if (state.addingEntries) {
                        StatusLine(StatusKind.Working, stringResource(Res.string.daylio_adding_entries))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        StatusLine(StatusKind.Working, pluralStringResource(Res.plurals.daylio_adding_photos, state.total, state.done, state.total))
                        LinearProgressIndicator(progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
                    }

                DaylioImportState.SavingAttachments -> {
                    StatusLine(StatusKind.Working, stringResource(Res.string.daylio_saving_attachments))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }

                else -> StatusLine(StatusKind.Good, stringResource(Res.string.daylio_imported))
            }
        }
    }
}

/** Step 2: the summary, any error from the last attempt, and one card per Daylio group. */
@Composable
private fun MappingList(
    state: DaylioImportState.Mapping,
    onChoice: (Long, ActivityChoice) -> Unit,
    onGroup: (Long, ActivityChoice) -> Unit,
) {
    val byGroup = state.rows.groupBy { it.groupId }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.screen)) {
        state.error?.let { error ->
            item(key = "error") {
                StatusLine(StatusKind.Problem, stringResource(Res.string.daylio_mapping_error, error.text()), Modifier.testTag("daylio-mapping-error"))
            }
        }
        item(key = "summary") {
            val s = state.summary
            val counts = listOfNotNull(
                pluralStringResource(Res.plurals.daylio_entries, s.entries, s.entries),
                pluralStringResource(Res.plurals.daylio_photos, s.photos, s.photos),
                if (s.others > 0) pluralStringResource(Res.plurals.daylio_others, s.others, s.others) else null,
            ).joinToString(" · ")
            SectionCard(title = counts) { Muted(stringResource(Res.string.daylio_mapping_hint)) }
        }
        for (group in state.groups) {
            val rows = byGroup[group.id].orEmpty()
            if (rows.isEmpty()) continue
            item(key = "g${group.id}") { GroupCard(group, rows, state, onChoice, onGroup) }
        }
    }
}

/** One Daylio group: its name with "Set all to…", then each activity with its choice. */
@Composable
private fun GroupCard(
    group: DaylioTagGroup,
    rows: List<ActivityRow>,
    state: DaylioImportState.Mapping,
    onChoice: (Long, ActivityChoice) -> Unit,
    onGroup: (Long, ActivityChoice) -> Unit,
) {
    SectionCard(title = null, modifier = Modifier.testTag("daylio-group-${group.id}")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
            Text(group.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).semantics { heading() })
            val sleep = state.sleepAvailable && rows.any { sleepHours(it.name) != null }
            ChoiceMenu(
                label = stringResource(Res.string.daylio_set_all),
                options = groupOptions(sleep),
                onPick = { onGroup(group.id, it) },
            )
        }
        rows.forEachIndexed { i, row ->
            if (i > 0) HorizontalDivider()
            ActivityLine(row, state.existingTrackers, state.sleepAvailable, onChoice)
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
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
            Column(Modifier.weight(1f).testTag("daylio-activity-${row.tagId}")) {
                Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(
                    pluralStringResource(Res.plurals.daylio_entries, row.uses, row.uses) +
                        if (row.archived) " · " + stringResource(Res.string.daylio_archived_in_daylio) else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val hours = if (sleepAvailable) sleepHours(row.name) else null
            ChoiceMenu(
                label = choiceLabel(row.choice, trackers),
                options = rowOptions(trackers, hours),
                onPick = { onChoice(row.tagId, it) },
                modifier = Modifier.testTag("daylio-choice-${row.tagId}"),
            )
        }
        val clash = row.clashLabel
        if (clash != null && row.choice == ActivityChoice.NewTracker) {
            StatusLine(StatusKind.Attention, stringResource(Res.string.daylio_same_name, clash), Modifier.testTag("daylio-same-name-${row.tagId}"))
        }
    }
}

@Composable
private fun ChoiceMenu(label: String, options: List<Pair<String, ActivityChoice>>, onPick: (ActivityChoice) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.widthIn(max = MenuMaxWidth)) {
        OutlinedButton(onClick = { open = true }) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(LatticeIcons.ExpandMore, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((text, choice) in options) {
                DropdownMenuItem(text = { Text(text) }, onClick = {
                    open = false
                    onPick(choice)
                })
            }
        }
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
