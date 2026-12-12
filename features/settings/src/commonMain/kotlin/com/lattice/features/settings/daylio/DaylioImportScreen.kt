package com.lattice.features.settings.daylio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import com.lattice.features.settings.DocumentActions
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel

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
        state is DaylioImportState.Done
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = holding,
        onBackCompleted = { /* an import is running or written: stay until the restart */ },
    )
    var confirming by rememberSaveable { mutableStateOf(false) }
    val pick = { documents?.openDocument { read -> viewModel.onFilePicked(read) } }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("Import from Daylio") },
                navigationIcon = { TextButton(onClick = onBack, enabled = !holding) { Text("Back") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val s = state) {
                DaylioImportState.Idle -> Intro(enabled = documents != null, onPick = { pick() })
                DaylioImportState.Reading -> Working("Reading the backup…", null)
                is DaylioImportState.Failed -> Intro(
                    enabled = documents != null,
                    error = s.message,
                    onPick = { viewModel.reset(); pick() },
                )
                is DaylioImportState.Mapping -> MappingList(
                    state = s,
                    onChoice = viewModel::setChoice,
                    onGroup = viewModel::setGroup,
                    onImport = { confirming = true },
                )
                is DaylioImportState.Importing -> Working(
                    if (s.total > 0) "Adding photos: ${s.done} of ${s.total}" else "Working…",
                    if (s.total > 0) s.done.toFloat() / s.total else null,
                )
                is DaylioImportState.Attachments, is DaylioImportState.Done -> Working("Imported.", 1f)
            }
        }
    }

    val mapping = state as? DaylioImportState.Mapping
    if (confirming && mapping != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Import from Daylio?") },
            text = { Text(confirmQuestion(mapping.summary)) },
            confirmButton = {
                TextButton(onClick = { confirming = false; viewModel.startImport() }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }

    (state as? DaylioImportState.Attachments)?.let { a ->
        val things = if (a.count == 1) "1 other attachment" else "${a.count} other attachments"
        AlertDialog(
            onDismissRequest = { /* Save or Skip: the file may not be readable after the restart */ },
            title = { Text("Other attachments") },
            text = {
                Text(
                    "The backup also holds $things (a video or audio clip, for example). " +
                        "Lattice can save ${if (a.count == 1) "it" else "them"} to a folder you choose, unencrypted. " +
                        "Nothing is saved unless you pick a folder.",
                )
            },
            confirmButton = {
                TextButton(onClick = { documents?.createInFolder { create -> viewModel.saveAttachments(create) } }) {
                    Text("Save $things…")
                }
            },
            dismissButton = { TextButton(onClick = viewModel::skipAttachments) { Text("Skip") } },
        )
    }

    (state as? DaylioImportState.Done)?.let { done ->
        AlertDialog(
            onDismissRequest = { /* must restart: the screens still hold the old journal */ },
            title = { Text("Import complete") },
            text = {
                Text(
                    listOfNotNull(done.message, done.attachmentsMessage, "Lattice will restart to load the imported entries.")
                        .joinToString("\n\n"),
                )
            },
            confirmButton = { TextButton(onClick = onImportCompleted) { Text("Restart") } },
        )
    }
}

@Composable
private fun Intro(enabled: Boolean, onPick: () -> Unit, error: String? = null) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Adds the entries, activities and photos from a Daylio backup (.daylio) to your journal. " +
                "Nothing in Lattice is replaced. Next you choose what each Daylio activity becomes.",
            style = MaterialTheme.typography.bodyMedium,
        )
        error?.let {
            Card(Modifier.fillMaxWidth()) {
                Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        }
        Button(onClick = onPick, enabled = enabled) { Text(if (error == null) "Choose Daylio backup" else "Choose another file") }
        if (!enabled) Text("Importing files is not available on this device.", style = MaterialTheme.typography.bodySmall)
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
        item {
            val s = state.summary
            Text(
                "${s.entries} ${if (s.entries == 1) "entry" else "entries"} · ${s.photos} ${if (s.photos == 1) "photo" else "photos"}" +
                    if (s.others > 0) " · ${s.others} other" else "",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Choose what each activity becomes. Places and contexts are added to the entry's note.",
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
                        label = "Set all to…",
                        options = groupOptions(sleep),
                        onPick = { onGroup(group.id, it) },
                    )
                }
            }
            items(rows, key = { it.tagId }) { row -> ActivityLine(row, trackers, state.sleepAvailable, onChoice) }
        }
        item {
            Button(onClick = onImport, modifier = Modifier.padding(top = 16.dp)) { Text("Import") }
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
                    "${row.uses} ${if (row.uses == 1) "entry" else "entries"}" + if (row.archived) " · archived in Daylio" else "",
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
                "Same name as your $clash tracker",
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
        OutlinedButton(onClick = { open = true }) { Text("$label ▾", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((text, choice) in options) {
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(choice) })
            }
        }
    }
}

private fun hoursText(h: Double): String = if (h % 1.0 == 0.0) h.toLong().toString() else h.toString()

private fun choiceLabel(choice: ActivityChoice, trackers: List<TrackerEntity>): String = when (choice) {
    is ActivityChoice.ExistingTracker -> trackers.firstOrNull { it.id == choice.trackerId }
        ?.let { "${it.emoji} ${it.label}" } ?: "Tracker"
    ActivityChoice.NewTracker -> "New tracker"
    is ActivityChoice.SleepHours -> "Sleep hours (${hoursText(choice.hours)} h)"
    ActivityChoice.Place -> "Place"
    ActivityChoice.Context -> "Context"
    ActivityChoice.Skip -> "Skip"
}

private fun rowOptions(trackers: List<TrackerEntity>, sleepHours: Double?): List<Pair<String, ActivityChoice>> = buildList {
    for (t in trackers) {
        add("${t.emoji} ${t.label}${if (t.archived) " (archived)" else ""}" to ActivityChoice.ExistingTracker(t.id))
    }
    add("New tracker" to ActivityChoice.NewTracker)
    if (sleepHours != null) add("Sleep hours (${hoursText(sleepHours)} h)" to ActivityChoice.SleepHours(sleepHours))
    add("Place" to ActivityChoice.Place)
    add("Context" to ActivityChoice.Context)
    add("Skip" to ActivityChoice.Skip)
}

private fun groupOptions(sleep: Boolean): List<Pair<String, ActivityChoice>> = buildList {
    add("New tracker" to ActivityChoice.NewTracker)
    // Each hour-range row gets its own hours; the group's other rows keep their choice.
    if (sleep) add("Sleep hours" to ActivityChoice.SleepHours(0.0))
    add("Place" to ActivityChoice.Place)
    add("Context" to ActivityChoice.Context)
    add("Skip" to ActivityChoice.Skip)
}
