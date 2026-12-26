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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.data.backup.ExportForm
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.StatusCard
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.components.StatusLine
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.platform.PrivateScreen
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.encryption.EncryptionPurpose
import com.lattice.features.settings.encryption.EncryptionResult
import com.lattice.features.settings.encryption.SecretPage
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.arrived_no_photos
import com.lattice.features.settings.resources.cancel
import com.lattice.features.settings.resources.data_arrived
import com.lattice.features.settings.resources.data_arrived_day
import com.lattice.features.settings.resources.data_arrived_open
import com.lattice.features.settings.resources.data_auto_backup
import com.lattice.features.settings.resources.data_auto_backup_explainer
import com.lattice.features.settings.resources.data_auto_backup_load_error
import com.lattice.features.settings.resources.data_auto_backup_off
import com.lattice.features.settings.resources.data_change_folder
import com.lattice.features.settings.resources.data_choose_folder
import com.lattice.features.settings.resources.data_daylio_button
import com.lattice.features.settings.resources.data_daylio_explainer
import com.lattice.features.settings.resources.data_dismiss
import com.lattice.features.settings.resources.data_export
import com.lattice.features.settings.resources.data_export_button
import com.lattice.features.settings.resources.data_export_choose
import com.lattice.features.settings.resources.data_export_encrypted
import com.lattice.features.settings.resources.data_export_encrypted_detail
import com.lattice.features.settings.resources.data_export_explainer
import com.lattice.features.settings.resources.data_export_kind_title
import com.lattice.features.settings.resources.data_export_plain
import com.lattice.features.settings.resources.data_export_plain_detail
import com.lattice.features.settings.resources.data_folder
import com.lattice.features.settings.resources.data_from_daylio
import com.lattice.features.settings.resources.data_import_button
import com.lattice.features.settings.resources.data_import_complete
import com.lattice.features.settings.resources.data_import_explainer
import com.lattice.features.settings.resources.data_import_photos_pending
import com.lattice.features.settings.resources.data_readable
import com.lattice.features.settings.resources.data_readable_confirm
import com.lattice.features.settings.resources.data_readable_delete
import com.lattice.features.settings.resources.data_readable_text
import com.lattice.features.settings.resources.data_readable_title
import com.lattice.features.settings.resources.data_replace_confirm
import com.lattice.features.settings.resources.data_replace_title
import com.lattice.features.settings.resources.data_replace_warning
import com.lattice.features.settings.resources.data_restart
import com.lattice.features.settings.resources.data_restart_encryption_on
import com.lattice.features.settings.resources.data_restart_explainer
import com.lattice.features.settings.resources.data_restore
import com.lattice.features.settings.resources.data_share
import com.lattice.features.settings.resources.data_unavailable
import com.lattice.features.settings.resources.data_unlock_button
import com.lattice.features.settings.resources.data_unlock_explainer
import com.lattice.features.settings.resources.data_unlock_title
import com.lattice.features.settings.resources.encryption_change
import com.lattice.features.settings.resources.encryption_check
import com.lattice.features.settings.resources.encryption_check_overdue
import com.lattice.features.settings.resources.encryption_done
import com.lattice.features.settings.resources.encryption_done_later
import com.lattice.features.settings.resources.encryption_done_no_folder
import com.lattice.features.settings.resources.encryption_done_text
import com.lattice.features.settings.resources.encryption_done_title
import com.lattice.features.settings.resources.encryption_encrypt
import com.lattice.features.settings.resources.encryption_more
import com.lattice.features.settings.resources.encryption_new_code
import com.lattice.features.settings.resources.encryption_off_action
import com.lattice.features.settings.resources.encryption_off_confirm
import com.lattice.features.settings.resources.encryption_off_explainer
import com.lattice.features.settings.resources.encryption_off_text
import com.lattice.features.settings.resources.encryption_off_title
import com.lattice.features.settings.resources.encryption_off_warning
import com.lattice.features.settings.resources.encryption_on_explainer
import com.lattice.features.settings.resources.encryption_on_since
import com.lattice.features.settings.resources.encryption_secret
import com.lattice.features.settings.resources.encryption_set_up_again
import com.lattice.features.settings.resources.encryption_title
import com.lattice.features.settings.resources.encryption_unreadable
import com.lattice.features.settings.resources.encryption_unreadable_explainer
import com.lattice.features.settings.resources.phone_backup
import com.lattice.features.settings.resources.phone_backup_day
import com.lattice.features.settings.resources.phone_backup_left_out
import com.lattice.features.settings.resources.phone_backup_no_google
import com.lattice.features.settings.resources.phone_backup_no_photos
import com.lattice.features.settings.resources.phone_backup_older
import com.lattice.features.settings.resources.phone_backup_soon
import com.lattice.features.settings.resources.phone_backup_stopped
import com.lattice.features.settings.resources.phone_backup_too_large
import com.lattice.features.settings.resources.retry
import com.lattice.features.settings.resources.settings_backup_restore
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** What the Data screen's controls do; [DataScreen] builds it from its view model and the pickers. */
class DataActions(
    val onExport: (ExportForm) -> Unit,
    val onImport: () -> Unit,
    val onOpenArrived: () -> Unit,
    val onChooseFolder: () -> Unit,
    val onTurnOff: () -> Unit,
    val onRetryLoad: () -> Unit,
    val onDismissMessage: () -> Unit,
    val onConfirmImport: () -> Unit,
    val onCancelImport: () -> Unit,
    val onImportCompleted: () -> Unit,
    val onEncryption: (EncryptionPurpose) -> Unit,
    val onTurnOffEncryption: () -> Unit,
    /** Null where files can't be shared. */
    val onShare: (() -> Unit)?,
    val onDeleteReadable: (folder: String) -> Unit,
    val onTurnedOnSeen: () -> Unit,
    val onUnlockSecret: (String) -> Unit,
    val onUnlock: () -> Unit,
    val onCancelUnlock: () -> Unit,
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
    /** Opens the encryption pages. */
    onEncryption: (EncryptionPurpose) -> Unit,
    modifier: Modifier = Modifier,
    /** What those pages came to; [onEncryptionResultShown] once it is taken. */
    encryptionResult: EncryptionResult? = null,
    onEncryptionResultShown: () -> Unit = {},
    /** Opens the Daylio import; null hides its card (no zip reader on this platform). */
    onDaylioImport: (() -> Unit)? = null,
    /** Starts with restoring the backup that came from another phone. */
    openArrived: Boolean = false,
    viewModel: DataViewModel = koinViewModel(),
    autoBackup: AutoBackupViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val auto by autoBackup.state.collectAsStateWithLifecycle()
    // Each time the screen comes back, ask again whether an import's photos are still unrestored.
    // And whether automatic backup has stopped: days may have passed with nothing else changing.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPhotoRecovery()
        autoBackup.recheckHealth()
        viewModel.refreshEncryption()
    }
    LaunchedEffect(encryptionResult) {
        if (encryptionResult != null) {
            viewModel.encryptionDone(encryptionResult)
            onEncryptionResultShown()
        }
    }
    var toOpen by rememberSaveable { mutableStateOf(openArrived) }
    LaunchedEffect(Unit) {
        if (toOpen) viewModel.openArrived()
        toOpen = false
    }
    if (state.unlock != null) PrivateScreen()
    DataContent(
        state = state,
        auto = auto,
        available = documents != null,
        actions = DataActions(
            onExport = { form ->
                val export = viewModel.newExport(form)
                documents?.createDocument(export.fileName) { write -> viewModel.export(export, write) }
            },
            onImport = { documents?.openDocument { read -> viewModel.importFrom(read) } },
            onOpenArrived = viewModel::openArrived,
            onChooseFolder = { documents?.pickFolder { uri -> autoBackup.chooseFolder(uri) } },
            onTurnOff = autoBackup::turnOff,
            onRetryLoad = autoBackup::retryLoad,
            onDismissMessage = viewModel::clearMessage,
            onConfirmImport = viewModel::confirmImport,
            onCancelImport = viewModel::cancelImport,
            onImportCompleted = onImportCompleted,
            onEncryption = onEncryption,
            onTurnOffEncryption = viewModel::turnOffEncryption,
            onShare = documents?.share?.let { share -> { viewModel.shareBackup(share) } },
            onDeleteReadable = autoBackup::deleteReadable,
            onTurnedOnSeen = viewModel::clearTurnedOn,
            onUnlockSecret = viewModel::onUnlockSecret,
            onUnlock = viewModel::unlock,
            onCancelUnlock = viewModel::cancelUnlock,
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
        isBackEnabled = state.holdsBack || state.unlock != null,
        // While it holds Back, the import must finish and the app restart.
        onBackCompleted = { if (!state.holdsBack) actions.onCancelUnlock() },
    )
    if (state.unlock != null) {
        UnlockPage(state.unlock, state.busy, actions, modifier)
        return
    }
    var choosingExport by remember { mutableStateOf(false) }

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
            state.encryption?.let { EncryptionCard(it, state, actions) }
            SectionCard(title = stringResource(Res.string.data_export)) {
                Muted(stringResource(Res.string.data_export_explainer))
                if (state.working == DataCard.Export) WorkingBar("data-working-export")
                Button(
                    // Until it is known whether exports are encrypted, neither the choice nor the file's name can be right.
                    onClick = { if (state.encryption == EncryptionCard.Off) actions.onExport(ExportForm.AS_SET) else choosingExport = true },
                    enabled = enabled && state.encryption != null,
                ) { Text(stringResource(Res.string.data_export_button)) }
                ResultLine(state.message, DataCard.Export, actions.onDismissMessage)
            }
            SectionCard(title = stringResource(Res.string.data_restore)) {
                Muted(stringResource(Res.string.data_import_explainer))
                if (state.working == DataCard.Import) WorkingBar("data-working-import")
                state.phone?.arrived?.let { copy ->
                    Muted(arrivedText(copy, state.phoneDay))
                    OutlinedButton(onClick = actions.onOpenArrived, enabled = !state.busy && !state.imported) {
                        Text(stringResource(Res.string.data_arrived_open))
                    }
                }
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

    if (choosingExport) {
        ExportDialog(
            onChoose = {
                choosingExport = false
                actions.onExport(it)
            },
            onDismiss = { choosingExport = false },
        )
    }

    state.turnedOn?.let { result ->
        AlertDialog(
            onDismissRequest = actions.onTurnedOnSeen,
            title = { Text(stringResource(Res.string.encryption_done_title)) },
            text = {
                Text(
                    stringResource(
                        when (result) {
                            EncryptionResult.TURNED_ON_NO_FOLDER -> Res.string.encryption_done_no_folder
                            EncryptionResult.TURNED_ON_BACKUP_LATER -> Res.string.encryption_done_later
                            else -> Res.string.encryption_done_text
                        },
                    ),
                )
            },
            confirmButton = { TextButton(onClick = actions.onTurnedOnSeen) { Text(stringResource(Res.string.encryption_done)) } },
        )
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
                val restart = stringResource(
                    if (state.importPhotosPending) Res.string.data_import_photos_pending else Res.string.data_restart_explainer,
                )
                val encryption = if (state.importTurnedEncryptionOn) "\n\n" + stringResource(Res.string.data_restart_encryption_on) else ""
                Text(restart + encryption)
            },
            confirmButton = { TextButton(onClick = actions.onImportCompleted) { Text(stringResource(Res.string.data_restart)) } },
        )
    }
}

/**
 * The automatic backup card: its state line ([AutoBackupUiState.status]),
 * the folder, the explainer, any folder or load error, and the folder buttons. Choosing a folder needs only the pickers; it stays enabled during an export.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoBackupCard(auto: AutoBackupUiState, available: Boolean, actions: DataActions) {
    SectionCard(title = stringResource(Res.string.data_auto_backup)) {
        auto.status?.let { status ->
            Box(if (auto.summary is BackupSummary.Stopped) Modifier.testTag("auto-backup-stopped") else Modifier) {
                Box(Modifier.testTag("auto-backup-status")) {
                    if (status.kind == null) Muted(status.text.text()) else StatusLine(status.kind, status.text.text())
                }
            }
        }
        auto.folderUri?.let { Muted(stringResource(Res.string.data_folder, folderLabel(it))) }
        Muted(stringResource(Res.string.data_auto_backup_explainer))
        ReadableBackups(auto, actions)
        auto.error?.let { StatusLine(StatusKind.Problem, it.text()) }
        if (auto.loadError) {
            StatusLine(StatusKind.Problem, stringResource(Res.string.data_auto_backup_load_error), Modifier.testTag("auto-backup-load-error"))
            OutlinedButton(onClick = actions.onRetryLoad) { Text(stringResource(Res.string.retry)) }
        }
        if (!auto.loadError) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                // Until the settings are read, a pick could replace a folder the card has not shown yet.
                OutlinedButton(onClick = actions.onChooseFolder, enabled = available && auto.summary != null) {
                    Text(stringResource(if (auto.folderUri == null) Res.string.data_choose_folder else Res.string.data_change_folder))
                }
                if (auto.folderUri != null) {
                    TextButton(onClick = actions.onTurnOff) { Text(stringResource(Res.string.data_auto_backup_off)) }
                }
            }
        }
    }
}

/** The older backups in the folder that anyone can read, and deleting them (#195). */
@Composable
private fun ReadableBackups(auto: AutoBackupUiState, actions: DataActions) {
    val folder = auto.folderUri ?: return
    // The question names the folder: another one needs asking again.
    var asking by remember(folder) { mutableStateOf(false) }
    if (auto.readable > 0) {
        StatusLine(StatusKind.Attention, pluralStringResource(Res.plurals.data_readable, auto.readable, auto.readable))
        OutlinedButton(onClick = { asking = true }, enabled = !auto.deleting) { Text(stringResource(Res.string.data_readable_delete)) }
    }
    auto.deleted?.let { StatusLine(it.kind ?: StatusKind.Good, it.text.text(), Modifier.testTag("readable-deleted").announced()) }
    if (asking && auto.readable > 0) {
        ConfirmDialog(
            title = pluralStringResource(Res.plurals.data_readable_title, auto.readable, auto.readable),
            text = stringResource(Res.string.data_readable_text, folderLabel(folder)),
            confirmText = pluralStringResource(Res.plurals.data_readable_confirm, auto.readable, auto.readable),
            onConfirm = {
                asking = false
                actions.onDeleteReadable(folder)
            },
            onDismiss = { asking = false },
        )
    }
}

/** Whether backups are encrypted, and what can be done about it (#195). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EncryptionCard(card: EncryptionCard, state: DataUiState, actions: DataActions) {
    // A restore may take over the backup's encryption: nothing here may change under it.
    val enabled = !state.busy && !state.imported
    var turningOff by remember { mutableStateOf(false) }
    SectionCard(
        title = stringResource(Res.string.encryption_title),
        modifier = Modifier.testTag("encryption-card"),
        trailing = if (card == EncryptionCard.Off) null else ({ EncryptionMenu(card, enabled, actions) { turningOff = true } }),
    ) {
        when (card) {
            EncryptionCard.Off -> {
                StatusLine(StatusKind.Attention, stringResource(Res.string.encryption_off_warning))
                Muted(stringResource(Res.string.encryption_off_explainer))
                Button(onClick = { actions.onEncryption(EncryptionPurpose.SET_UP) }, enabled = enabled) {
                    Text(stringResource(Res.string.encryption_encrypt))
                }
            }

            is EncryptionCard.On -> {
                StatusLine(StatusKind.Good, stringResource(Res.string.encryption_on_since, card.since))
                Muted(stringResource(Res.string.encryption_on_explainer, card.checked))
                state.phone?.takeUnless { it.asks }?.let { PhoneBackupLines(it, state) }
                if (card.overdue) StatusLine(StatusKind.Attention, stringResource(Res.string.encryption_check_overdue))
                if (state.working == DataCard.Encryption) WorkingBar("data-working-encryption")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                    actions.onShare?.let { share ->
                        OutlinedButton(onClick = share, enabled = enabled) { Text(stringResource(Res.string.data_share)) }
                    }
                    OutlinedButton(onClick = { actions.onEncryption(EncryptionPurpose.CHECK) }, enabled = enabled) {
                        Text(stringResource(Res.string.encryption_check))
                    }
                    TextButton(onClick = { actions.onEncryption(EncryptionPurpose.CHANGE_PASSWORD) }, enabled = enabled) {
                        Text(stringResource(Res.string.encryption_change))
                    }
                }
            }

            EncryptionCard.Unreadable -> {
                StatusLine(StatusKind.Problem, stringResource(Res.string.encryption_unreadable))
                Muted(stringResource(Res.string.encryption_unreadable_explainer))
                Button(onClick = { actions.onEncryption(EncryptionPurpose.SET_UP) }, enabled = enabled) {
                    Text(stringResource(Res.string.encryption_set_up_again))
                }
            }
        }
        ResultLine(state.message, DataCard.Encryption, actions.onDismissMessage)
    }
    if (turningOff) {
        ConfirmDialog(
            title = stringResource(Res.string.encryption_off_title),
            text = stringResource(Res.string.encryption_off_text),
            confirmText = stringResource(Res.string.encryption_off_confirm),
            onConfirm = {
                turningOff = false
                actions.onTurnOffEncryption()
            },
            onDismiss = { turningOff = false },
        )
    }
}

/** The backup that came from another phone, for the restore card. */
@Composable
private fun arrivedText(copy: PhoneCopy, day: String?): String {
    val text = day?.let { stringResource(Res.string.data_arrived_day, it) } ?: stringResource(Res.string.data_arrived)
    return if (copy.photos) text else text + " " + stringResource(Res.string.arrived_no_photos)
}

/** What Android carries by itself, and what is wrong with it, if anything. */
@Composable
private fun PhoneBackupLines(phone: PhoneBackupState, state: DataUiState) {
    // Never made and not being made: "within a day" is no longer true.
    if (phone.made != null || !state.phoneStopped) Muted(phoneCopyText(phone, state.phoneDay), Modifier.testTag("phone-backup"))
    if (state.phoneStopped) StatusLine(StatusKind.Attention, stringResource(Res.string.phone_backup_stopped))
    if (phone.photosLeftOut > 0) {
        StatusLine(StatusKind.Attention, pluralStringResource(Res.plurals.phone_backup_left_out, phone.photosLeftOut, phone.photosLeftOut))
    }
}

/** What Android carries by itself, and what Google's copy lacks. */
@Composable
private fun phoneCopyText(phone: PhoneBackupState, day: String?): String {
    if (phone.made == null) return stringResource(Res.string.phone_backup_soon)
    val text = day?.let { stringResource(Res.string.phone_backup_day, it) } ?: stringResource(Res.string.phone_backup)
    // Not even the one for a new phone has them: with photos it can't be restored.
    if (!phone.made.photos) return text + " " + stringResource(Res.string.phone_backup_too_large)
    return when (phone.google) {
        GoogleCopy.WHOLE -> text
        GoogleCopy.NO_PHOTOS -> text + " " + stringResource(Res.string.phone_backup_no_photos)
        GoogleCopy.OLDER -> text + " " + stringResource(Res.string.phone_backup_older)
        GoogleCopy.NONE -> text + " " + stringResource(Res.string.phone_backup_no_google)
    }
}

/** The two things that are rarely needed. A new code needs the settings that are there. */
@Composable
private fun EncryptionMenu(card: EncryptionCard, enabled: Boolean, actions: DataActions, onTurnOff: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.testTag("encryption-more")) {
            Icon(LatticeIcons.More, contentDescription = stringResource(Res.string.encryption_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (card is EncryptionCard.On) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.encryption_new_code)) },
                    onClick = {
                        open = false
                        actions.onEncryption(EncryptionPurpose.NEW_CODE)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.encryption_off_action)) },
                onClick = {
                    open = false
                    onTurnOff()
                },
            )
        }
    }
}

/** Encrypted unless the owner picks otherwise, each time. */
@Composable
private fun ExportDialog(onChoose: (ExportForm) -> Unit, onDismiss: () -> Unit) {
    var form by remember { mutableStateOf(ExportForm.AS_SET) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.data_export_kind_title)) },
        text = {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.item)) {
                ExportOption(form == ExportForm.AS_SET, Res.string.data_export_encrypted, Res.string.data_export_encrypted_detail) { form = ExportForm.AS_SET }
                ExportOption(form == ExportForm.PLAIN, Res.string.data_export_plain, Res.string.data_export_plain_detail) { form = ExportForm.PLAIN }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(form) }) { Text(stringResource(Res.string.data_export_choose)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun ExportOption(selected: Boolean, title: StringResource, detail: StringResource, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = Spacing.item),
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Muted(stringResource(detail))
        }
    }
}

/** Asks for the password of an encrypted backup, in place of the page (#195). */
@Composable
private fun UnlockPage(unlock: UnlockUiState, busy: Boolean, actions: DataActions, modifier: Modifier) = SecretPage(
    title = stringResource(Res.string.data_unlock_title),
    explainer = stringResource(Res.string.data_unlock_explainer),
    label = stringResource(Res.string.encryption_secret),
    button = stringResource(Res.string.data_unlock_button),
    secret = unlock.secret,
    problem = unlock.problem?.text(),
    busy = busy,
    onSecret = actions.onUnlockSecret,
    onGoOn = actions.onUnlock,
    onBack = actions.onCancelUnlock,
    modifier = modifier,
)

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
