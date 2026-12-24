package com.lattice.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.StatusCard
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.components.StatusLine
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.data_auto_backup
import com.lattice.features.settings.resources.data_auto_backup_explainer
import com.lattice.features.settings.resources.data_auto_backup_load_error
import com.lattice.features.settings.resources.data_auto_backup_not_encrypted
import com.lattice.features.settings.resources.data_auto_backup_off
import com.lattice.features.settings.resources.data_change_folder
import com.lattice.features.settings.resources.data_choose_folder
import com.lattice.features.settings.resources.data_daylio_button
import com.lattice.features.settings.resources.data_daylio_explainer
import com.lattice.features.settings.resources.data_dismiss
import com.lattice.features.settings.resources.data_export
import com.lattice.features.settings.resources.data_export_button
import com.lattice.features.settings.resources.data_export_explainer
import com.lattice.features.settings.resources.data_export_warning
import com.lattice.features.settings.resources.data_folder
import com.lattice.features.settings.resources.data_from_daylio
import com.lattice.features.settings.resources.data_import_button
import com.lattice.features.settings.resources.data_import_complete
import com.lattice.features.settings.resources.data_import_explainer
import com.lattice.features.settings.resources.data_import_photos_pending
import com.lattice.features.settings.resources.data_replace_confirm
import com.lattice.features.settings.resources.data_replace_title
import com.lattice.features.settings.resources.data_replace_warning
import com.lattice.features.settings.resources.data_restart
import com.lattice.features.settings.resources.data_restart_explainer
import com.lattice.features.settings.resources.data_restore
import com.lattice.features.settings.resources.data_unavailable
import com.lattice.features.settings.resources.retry
import com.lattice.features.settings.resources.settings_backup_restore
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** What the Data screen's controls do; [DataScreen] builds it from its view model and the pickers. */
class DataActions(
    val onExport: () -> Unit,
    val onImport: () -> Unit,
    val onChooseFolder: () -> Unit,
    val onTurnOff: () -> Unit,
    val onRetryLoad: () -> Unit,
    val onDismissMessage: () -> Unit,
    val onConfirmImport: () -> Unit,
    val onCancelImport: () -> Unit,
    val onImportCompleted: () -> Unit,
    val onBack: () -> Unit,
)

/**
 * Backup and restore: automatic backup, export, import and the Daylio import. Import replaces
 * everything after a confirmation that shows the file's counts; once it succeeds, a dialog that
 * cannot be dismissed calls [onImportCompleted], which restarts the app so nothing keeps the old data.
 */
@Composable
fun DataScreen(
    documents: DocumentActions?,
    onImportCompleted: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the Daylio import; null hides its card (no zip reader on this platform). */
    onDaylioImport: (() -> Unit)? = null,
    viewModel: DataViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val auto by viewModel.autoBackup.collectAsStateWithLifecycle()
    // Each time the screen comes back, ask again whether an import's photos are still unrestored.
    // And whether automatic backup has stopped: days may have passed with nothing else changing.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPhotoRecovery()
        viewModel.recheckBackupHealth()
    }
    DataContent(
        state = state,
        auto = auto,
        available = documents != null,
        actions = DataActions(
            onExport = { documents?.createDocument(viewModel.exportFileName()) { write -> viewModel.export(write) } },
            onImport = { documents?.openDocument { read -> viewModel.importFrom(read) } },
            onChooseFolder = { documents?.pickFolder { uri -> viewModel.chooseBackupFolder(uri) } },
            onTurnOff = viewModel::clearBackupFolder,
            onRetryLoad = viewModel::retryAutoBackupLoad,
            onDismissMessage = viewModel::clearMessage,
            onConfirmImport = viewModel::confirmImport,
            onCancelImport = viewModel::cancelImport,
            onImportCompleted = onImportCompleted,
            onBack = onBack,
        ),
        onDaylioImport = onDaylioImport,
        modifier = modifier,
    )
}

/**
 * The Data screen (#171): photo recovery, then cards for automatic backup, export, restore and the
 * Daylio import. A result shows in the card it came from, the progress bar in the working card.
 * With [available] false (no file pickers) every file action is disabled and the page says so.
 * Back stays on the screen while an import is written and after it, until the restart (#28).
 */
@Composable
internal fun DataContent(
    state: DataUiState,
    auto: AutoBackupUiState,
    available: Boolean,
    actions: DataActions,
    onDaylioImport: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val enabled = available && !state.busy && !state.imported
    // An import being written, or written and waiting for the restart: stay (#28).
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = state.holdsBack,
        onBackCompleted = { /* the import must finish and the app restart */ },
    )

    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.settings_backup_restore),
        onBack = actions.onBack,
        backEnabled = !state.holdsBack,
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.screen),
        ) {
            if (!available) Muted(stringResource(Res.string.data_unavailable), Modifier.testTag("data-unavailable"))
            state.photoRecoveryMessage?.let {
                StatusCard(StatusKind.Attention, it.text(), Modifier.testTag("data-photo-recovery"))
            }
            AutoBackupCard(auto, available, actions)
            SectionCard(title = stringResource(Res.string.data_export)) {
                Muted(stringResource(Res.string.data_export_explainer))
                StatusLine(StatusKind.Attention, stringResource(Res.string.data_export_warning))
                if (state.working == DataCard.Export) WorkingBar("data-working-export")
                Button(onClick = actions.onExport, enabled = enabled) { Text(stringResource(Res.string.data_export_button)) }
                ResultLine(state.message, DataCard.Export, actions.onDismissMessage)
            }
            SectionCard(title = stringResource(Res.string.data_restore)) {
                Muted(stringResource(Res.string.data_import_explainer))
                if (state.working == DataCard.Import) WorkingBar("data-working-import")
                OutlinedButton(onClick = actions.onImport, enabled = enabled) { Text(stringResource(Res.string.data_import_button)) }
                ResultLine(state.message, DataCard.Import, actions.onDismissMessage)
            }
            if (onDaylioImport != null && available) {
                SectionCard(title = stringResource(Res.string.data_from_daylio)) {
                    Muted(stringResource(Res.string.data_daylio_explainer))
                    OutlinedButton(onClick = onDaylioImport, enabled = enabled) { Text(stringResource(Res.string.data_daylio_button)) }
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
            onConfirm = actions.onConfirmImport,
            onDismiss = actions.onCancelImport,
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
            confirmButton = { TextButton(onClick = actions.onImportCompleted) { Text(stringResource(Res.string.data_restart)) } },
        )
    }
}

/**
 * The automatic backup card: its state line (the first that applies, [AutoBackupUiState.status]),
 * the folder, the explainer with "not encrypted" as a warning, any folder or load error, and the
 * folder buttons. Choosing a folder needs only the pickers; it stays enabled during an export.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoBackupCard(auto: AutoBackupUiState, available: Boolean, actions: DataActions) {
    SectionCard(title = stringResource(Res.string.data_auto_backup)) {
        auto.status?.let { status ->
            // The stopped message keeps its own tag (it is the one shown when the folder isn't lost).
            val stopped = auto.lostMessage == null && auto.stoppedMessage != null
            Box(if (stopped) Modifier.testTag("auto-backup-stopped") else Modifier) {
                Box(Modifier.testTag("auto-backup-status")) {
                    if (status.kind == null) Muted(status.text.text()) else StatusLine(status.kind, status.text.text())
                }
            }
        }
        auto.folderUri?.let { Muted(stringResource(Res.string.data_folder, folderLabel(it))) }
        Muted(stringResource(Res.string.data_auto_backup_explainer))
        StatusLine(StatusKind.Attention, stringResource(Res.string.data_auto_backup_not_encrypted))
        auto.error?.let { StatusLine(StatusKind.Problem, it.text()) }
        if (auto.loadError) {
            StatusLine(StatusKind.Problem, stringResource(Res.string.data_auto_backup_load_error), Modifier.testTag("auto-backup-load-error"))
            OutlinedButton(onClick = actions.onRetryLoad) { Text(stringResource(Res.string.retry)) }
        }
        if (!auto.loadError) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                OutlinedButton(onClick = actions.onChooseFolder, enabled = available) {
                    Text(stringResource(if (auto.folderUri == null) Res.string.data_choose_folder else Res.string.data_change_folder))
                }
                if (auto.folderUri != null) {
                    TextButton(onClick = actions.onTurnOff) { Text(stringResource(Res.string.data_auto_backup_off)) }
                }
            }
        }
    }
}

/** A card's result, shown only in the [card] it came from, with ✕ to dismiss it. */
@Composable
private fun ResultLine(message: DataMessage?, card: DataCard, onDismiss: () -> Unit) {
    if (message == null || message.card != card) return
    Row(
        Modifier.fillMaxWidth().testTag("data-result-${card.name.lowercase()}").announced(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
    ) {
        StatusLine(message.kind, message.text.text(), Modifier.weight(1f))
        IconButton(onClick = onDismiss, modifier = Modifier.testTag("data-dismiss")) {
            Icon(LatticeIcons.Close, contentDescription = stringResource(Res.string.data_dismiss))
        }
    }
}

@Composable
private fun WorkingBar(tag: String) {
    LinearProgressIndicator(Modifier.fillMaxWidth().testTag(tag))
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The last path segment of a tree URI, decoded a little for display (`.../tree/primary%3ADownload%2FX` gives `Download/X`). */
private fun folderLabel(uri: String): String =
    uri.substringAfterLast('/').replace("%3A", ":").replace("%2F", "/").substringAfter(':')
