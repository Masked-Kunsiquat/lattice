package com.lattice.features.people

import com.lattice.core.ui.components.AddButton
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.features.people.resources.people_could_not_save
import com.lattice.features.people.resources.people_could_not_delete
import com.lattice.core.ui.text.uiText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.SubPageScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.delete
import com.lattice.features.people.resources.labels_add
import com.lattice.features.people.resources.labels_add_button
import com.lattice.features.people.resources.labels_delete_text
import com.lattice.features.people.resources.labels_delete_title
import com.lattice.features.people.resources.labels_rename
import com.lattice.features.people.resources.labels_title
import com.lattice.features.people.resources.rename
import org.jetbrains.compose.resources.stringResource

/** What the labels screen can do. [LabelsViewModel] implements it; tests pass a fake. */
interface LabelsActions {
    fun add(name: String, onDone: () -> Unit = {})
    fun rename(id: Long, name: String, onDone: () -> Unit = {})

    /** Only for a custom label; it is removed from everyone who has it. */
    fun delete(id: Long)
}

class LabelsViewModel(private val relationships: RelationshipRepository) : ViewModel(), LabelsActions {
    /** Survives a rotation, so a save that finishes after it still closes its dialog. */
    val dialogSaves = DialogSaves()

    val labels: StateFlow<List<RelationshipLabel>> = relationships.labels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    fun clearMessage() {
        _message.value = null
    }

    override fun add(name: String, onDone: () -> Unit) = performStep(_message, uiText(Res.string.people_could_not_save), onDone) { relationships.addLabel(name) }

    override fun rename(id: Long, name: String, onDone: () -> Unit) =
        performStep(_message, uiText(Res.string.people_could_not_save), onDone) { relationships.renameLabel(id, name) }

    override fun delete(id: Long) = performStep(_message, uiText(Res.string.people_could_not_delete), {}) { relationships.deleteLabel(id) }
}

private sealed interface LabelDialog {
    data object Add : LabelDialog
    data class Rename(val label: RelationshipLabel) : LabelDialog
    data class Delete(val label: RelationshipLabel) : LabelDialog
}

/** Keeps the open dialog across rotation as its kind and label id (looked up again on restore). */
private fun labelDialogSaver(labels: List<RelationshipLabel>): Saver<LabelDialog?, Any> = Saver(
    save = { d ->
        when (d) {
            null -> null
            LabelDialog.Add -> arrayListOf<Any>("Add")
            is LabelDialog.Rename -> arrayListOf<Any>("Rename", d.label.id)
            is LabelDialog.Delete -> arrayListOf<Any>("Delete", d.label.id)
        }
    },
    restore = { saved ->
        val parts = saved as List<*>
        val label = labels.firstOrNull { it.id == parts.getOrNull(1) as? Long }
        when (parts.firstOrNull()) {
            "Add" -> LabelDialog.Add
            "Rename" -> label?.let { LabelDialog.Rename(it) }
            "Delete" -> label?.let { LabelDialog.Delete(it) }
            else -> null
        }
    },
)

@Composable
fun LabelsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LabelsViewModel = koinViewModel(),
) {
    val labels by viewModel.labels.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    LabelsContent(labels, viewModel, message, viewModel::clearMessage, onBack, modifier, viewModel.dialogSaves)
}

/** The relationship labels: rename any, delete custom ones (asks first), add more. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelsContent(
    labels: List<RelationshipLabel>,
    actions: LabelsActions,
    message: UiText?,
    onMessageShown: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    dialogSaves: DialogSaves = remember { DialogSaves() },
) {
    val messageText = message?.text()
    val snackbar = remember { SnackbarHostState() }
    var dialog by rememberSaveable(stateSaver = labelDialogSaver(labels)) { mutableStateOf<LabelDialog?>(null) }

    LaunchedEffect(messageText, dialog == null) {
        if (messageText != null && dialog == null) {
            snackbar.showSnackbar(messageText)
            onMessageShown()
        }
    }

    // Bumped whenever a dialog opens or closes, so a save that finishes late can tell whether the
    // dialog that started it is still the one on screen.
    var dialogToken by rememberSaveable { mutableIntStateOf(0) }

    fun open(d: LabelDialog) {
        onMessageShown()
        dialogToken++
        dialog = d
    }

    fun close() {
        dialogToken++
        dialog = null
        onMessageShown()
    }

    /**
     * Closes the dialog open right now when its save finishes; a no-op once that dialog is gone or
     * replaced. It goes through [dialogSaves] (owned by the ViewModel), so it still reaches the
     * dialog after a rotation rebuilt the screen.
     */
    fun closer(): () -> Unit {
        val started = dialogToken
        return { dialogSaves.finish(started) }
    }
    CloseOnSave(dialogSaves, dialogToken) { close() }

    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.labels_title),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding).fillMaxSize()) {
            items(labels, key = { it.id }) { label ->
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).testTag("label-${label.id}"))
                        TextButton(onClick = { open(LabelDialog.Rename(label)) }, modifier = Modifier.testTag("label-rename-${label.id}")) {
                            Text(stringResource(Res.string.rename))
                        }
                        if (label.builtinKey == null) {
                            TextButton(onClick = { open(LabelDialog.Delete(label)) }, modifier = Modifier.testTag("label-delete-${label.id}")) {
                                Text(stringResource(Res.string.delete))
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
            item(key = "add") {
                AddButton(stringResource(Res.string.labels_add_button), onClick = { open(LabelDialog.Add) }, modifier = Modifier.testTag("labels-add").padding(horizontal = 4.dp))
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        LabelDialog.Add -> NameDialog(stringResource(Res.string.labels_add), "", messageText, onSave = { name -> actions.add(name, closer()) }, onDismiss = ::close)
        is LabelDialog.Rename -> NameDialog(
            stringResource(Res.string.labels_rename),
            d.label.name,
            messageText,
            onSave = { name -> actions.rename(d.label.id, name, closer()) },
            onDismiss = ::close,
        )
        is LabelDialog.Delete -> ConfirmDialog(
            title = stringResource(Res.string.labels_delete_title, d.label.name),
            text = stringResource(Res.string.labels_delete_text),
            confirmText = stringResource(Res.string.delete),
            onConfirm = { actions.delete(d.label.id); close() },
            onDismiss = ::close,
        )
    }
}
