package com.lattice.features.settings

import com.lattice.features.settings.resources.data_auto_backup_explainer
import com.lattice.features.settings.resources.data_folder
import com.lattice.features.settings.resources.data_last_backup
import com.lattice.features.settings.resources.data_last_backup_none
import com.lattice.features.settings.resources.data_replace_warning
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
import com.lattice.core.ui.text.text
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.data_import_complete
import com.lattice.features.settings.resources.data_import_photos_pending
import com.lattice.features.settings.resources.data_auto_backup
import com.lattice.features.settings.resources.data_auto_backup_load_error
import com.lattice.features.settings.resources.data_auto_backup_off
import com.lattice.features.settings.resources.data_change_folder
import com.lattice.features.settings.resources.data_choose_folder
import com.lattice.features.settings.resources.data_daylio_button
import com.lattice.features.settings.resources.data_daylio_explainer
import com.lattice.features.settings.resources.data_export
import com.lattice.features.settings.resources.data_export_button
import com.lattice.features.settings.resources.data_export_explainer
import com.lattice.features.settings.resources.data_export_warning
import com.lattice.features.settings.resources.data_import
import com.lattice.features.settings.resources.data_import_button
import com.lattice.features.settings.resources.data_import_explainer
import com.lattice.features.settings.resources.data_replace_confirm
import com.lattice.features.settings.resources.data_replace_title
import com.lattice.features.settings.resources.data_restart
import com.lattice.features.settings.resources.data_restart_explainer
import com.lattice.features.settings.resources.data_unavailable
import com.lattice.features.settings.resources.ok
import com.lattice.features.settings.resources.retry
import com.lattice.features.settings.resources.settings_data
import org.jetbrains.compose.resources.stringResource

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
        title = stringResource(Res.string.settings_data),
        onBack = onBack,
        backEnabled = !state.holdsBack,
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            state.photoRecoveryMessage?.let {
                Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            Text(stringResource(Res.string.data_export), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(Res.string.data_export_explainer),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(Res.string.data_export_warning),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Button(
                onClick = { documents?.createDocument(viewModel.exportFileName()) { write -> viewModel.export(write) } },
                enabled = enabled,
            ) { Text(stringResource(Res.string.data_export_button)) }

            Text(stringResource(Res.string.data_import), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Text(
                stringResource(Res.string.data_import_explainer),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = { documents?.openDocument { read -> viewModel.importFrom(read) } },
                enabled = enabled,
            ) { Text(stringResource(Res.string.data_import_button)) }
            if (onDaylioImport != null && documents != null) {
                Text(
                    stringResource(Res.string.data_daylio_explainer),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = onDaylioImport, enabled = enabled) { Text(stringResource(Res.string.data_daylio_button)) }
            }

            Text(stringResource(Res.string.data_auto_backup), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Text(
                stringResource(Res.string.data_auto_backup_explainer),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (auto.loadError) {
                Text(
                    stringResource(Res.string.data_auto_backup_load_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("auto-backup-load-error"),
                )
                OutlinedButton(onClick = viewModel::retryAutoBackupLoad) { Text(stringResource(Res.string.retry)) }
            }
            auto.lostMessage?.let {
                Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            auto.error?.let {
                Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            auto.stoppedMessage?.let {
                Text(
                    it.text(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("auto-backup-stopped"),
                )
            }
            if (auto.folderUri != null) {
                Text(stringResource(Res.string.data_folder, folderLabel(auto.folderUri!!)), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(Res.string.data_last_backup, auto.lastBackupText ?: stringResource(Res.string.data_last_backup_none)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                auto.leftOutMessage?.let {
                    Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
            if (!auto.loadError) OutlinedButton(
                onClick = { documents?.pickFolder { uri -> viewModel.chooseBackupFolder(uri) } },
                enabled = documents != null,
            ) { Text(if (auto.folderUri == null) stringResource(Res.string.data_choose_folder) else stringResource(Res.string.data_change_folder)) }
            if (auto.folderUri != null) {
                TextButton(onClick = viewModel::clearBackupFolder) { Text(stringResource(Res.string.data_auto_backup_off)) }
            }

            if (documents == null) {
                Text(stringResource(Res.string.data_unavailable), style = MaterialTheme.typography.bodySmall)
            }

            state.message?.let { message ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(message.text.text(), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = viewModel::clearMessage) { Text(stringResource(Res.string.ok)) }
                    }
                }
            }
        }
    }

    state.pendingImport?.let { preview ->
        ConfirmDialog(
            title = stringResource(Res.string.data_replace_title),
            text = preview.question.text() + "\n\n" + stringResource(Res.string.data_replace_warning) +
                (preview.photoWarning?.text()?.let { "\n\n$it" } ?: ""),
            confirmText = stringResource(Res.string.data_replace_confirm),
            onConfirm = viewModel::confirmImport,
            onDismiss = viewModel::cancelImport,
        )
    }

    if (state.imported) {
        AlertDialog(
            onDismissRequest = { /* must restart: nothing may keep the old data */ },
            title = { Text(stringResource(Res.string.data_import_complete)) },
            text = {
                Text(
                    if (state.importPhotosPending) {
                        stringResource(Res.string.data_import_photos_pending)
                    } else {
                        stringResource(Res.string.data_restart_explainer)
                    },
                )
            },
            confirmButton = { TextButton(onClick = onImportCompleted) { Text(stringResource(Res.string.data_restart)) } },
        )
    }
}

/** The last path segment of a tree URI, decoded a little for display (`.../tree/primary%3ADownload%2FX` gives `Download/X`). */
private fun folderLabel(uri: String): String =
    uri.substringAfterLast('/').replace("%3A", ":").replace("%2F", "/").substringAfter(':')
