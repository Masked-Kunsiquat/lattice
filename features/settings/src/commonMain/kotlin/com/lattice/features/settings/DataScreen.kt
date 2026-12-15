package com.lattice.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.SubPageScaffold
import org.koin.compose.viewmodel.koinViewModel

/**
 * Export and import. Import replaces everything after an [AlertDialog] confirmation that shows the
 * file's counts; once it succeeds, a dialog that cannot be dismissed calls [onImportCompleted],
 * which restarts the app so nothing keeps the old data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataScreen(
    documents: DocumentActions?,
    onImportCompleted: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the Daylio import; null hides its button (no zip reader on this platform). */
    onDaylioImport: (() -> Unit)? = null,
    viewModel: DataViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val auto by viewModel.autoBackup.collectAsStateWithLifecycle()
    val enabled = documents != null && !state.busy && !state.imported
    // An import being written, or written and waiting for the restart: stay (#28).
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = state.holdsBack,
        onBackCompleted = { /* the import must finish and the app restart */ },
    )
    // Each time the screen comes back, ask again whether an import's photos are still unrestored.
    // And whether automatic backup has stopped: days may have passed with nothing else changing.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPhotoRecovery()
        viewModel.recheckBackupHealth()
    }

    SubPageScaffold(
        modifier = modifier,
        title = "Data",
        onBack = onBack,
        backEnabled = !state.holdsBack,
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            state.photoRecoveryMessage?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            Text("Export", style = MaterialTheme.typography.titleMedium)
            Text(
                "Saves all your entries, check-ins, people, trackers and photos to one zip file.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "The file is not encrypted. Anyone who opens it can read your journal, so keep it somewhere private.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Button(
                onClick = { documents?.createDocument(viewModel.exportFileName()) { write -> viewModel.export(write) } },
                enabled = enabled,
            ) { Text("Export to file") }

            Text("Import", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Text(
                "Replaces everything in Lattice with the contents of a Lattice export file (a .zip). You'll be asked to confirm first.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = { documents?.openDocument { read -> viewModel.importFrom(read) } },
                enabled = enabled,
            ) { Text("Import from file") }
            if (onDaylioImport != null && documents != null) {
                Text(
                    "Adds the history from a Daylio backup (.daylio) to your journal. Nothing here is replaced.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = onDaylioImport, enabled = enabled) { Text("Import from Daylio") }
            }

            Text("Automatic backup folder", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Text(
                "Once a day Lattice saves a copy of everything to a folder you choose, and keeps the newest 7 " +
                    "lattice-backup files there. It never touches other files. Backups are not encrypted.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (auto.loadError) {
                Text(
                    "Couldn't read the automatic backup settings.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("auto-backup-load-error"),
                )
                OutlinedButton(onClick = viewModel::retryAutoBackupLoad) { Text("Retry") }
            }
            auto.lostMessage?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            auto.error?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            auto.stoppedMessage?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("auto-backup-stopped"),
                )
            }
            if (auto.folderUri != null) {
                Text("Folder: ${folderLabel(auto.folderUri!!)}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Last backup: ${auto.lastBackupText ?: "none yet"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                auto.leftOutMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
            if (!auto.loadError) OutlinedButton(
                onClick = { documents?.pickFolder { uri -> viewModel.chooseBackupFolder(uri) } },
                enabled = documents != null,
            ) { Text(if (auto.folderUri == null) "Choose backup folder" else "Change backup folder") }
            if (auto.folderUri != null) {
                TextButton(onClick = viewModel::clearBackupFolder) { Text("Turn off automatic backup") }
            }

            if (documents == null) {
                Text("Export and import are not available on this device.", style = MaterialTheme.typography.bodySmall)
            }

            state.message?.let { message ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = viewModel::clearMessage) { Text("OK") }
                    }
                }
            }
        }
    }

    state.pendingImport?.let { preview ->
        ConfirmDialog(
            title = "Replace everything?",
            text = preview.question + "\n\nEverything in Lattice now is deleted and cannot be recovered. " +
                "Export first if you want to keep it." +
                (preview.photoWarning?.let { "\n\n$it" } ?: ""),
            confirmText = "Replace everything",
            onConfirm = viewModel::confirmImport,
            onDismiss = viewModel::cancelImport,
        )
    }

    if (state.imported) {
        AlertDialog(
            onDismissRequest = { /* must restart: nothing may keep the old data */ },
            title = { Text(IMPORT_COMPLETE_MESSAGE) },
            text = {
                Text(
                    if (state.importedMessage == IMPORT_PHOTOS_PENDING_MESSAGE) {
                        IMPORT_PHOTOS_PENDING_DETAIL
                    } else {
                        "Lattice will restart to load the imported data."
                    },
                )
            },
            confirmButton = { TextButton(onClick = onImportCompleted) { Text("Restart") } },
        )
    }
}

/** The last path segment of a tree URI, decoded a little for display (`.../tree/primary%3ADownload%2FX` gives `Download/X`). */
private fun folderLabel(uri: String): String =
    uri.substringAfterLast('/').replace("%3A", ":").replace("%2F", "/").substringAfter(':')
