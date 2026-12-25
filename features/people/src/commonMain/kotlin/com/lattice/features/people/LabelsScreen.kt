package com.lattice.features.people

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.ui.components.AddButton
import com.lattice.core.ui.components.CardBottom
import com.lattice.core.ui.components.CardTop
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.text.uiText
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.delete
import com.lattice.features.people.resources.labels_add
import com.lattice.features.people.resources.labels_add_button
import com.lattice.features.people.resources.labels_builtin_note
import com.lattice.features.people.resources.labels_delete_text
import com.lattice.features.people.resources.labels_delete_title
import com.lattice.features.people.resources.labels_rename
import com.lattice.features.people.resources.people_could_not_delete
import com.lattice.features.people.resources.people_could_not_save
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import org.jetbrains.compose.resources.stringResource

/** What the labels tab can do. [LabelsViewModel] implements it; tests pass a fake. */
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

    override fun add(name: String, onDone: () -> Unit) = performStep(_message, uiText(Res.string.people_could_not_save), onDone) {
        relationships.addLabel(name)
    }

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

/**
 * The labels tab (#170): one card of the labels in their stored order, built-ins tagged. A tap
 * opens the rename dialog, which explains a built-in or offers Delete for your own (closing itself
 * first, then asking). [snackbar] is the screen's, for messages while no dialog is open.
 */
@Composable
fun LabelsContent(
    labels: List<RelationshipLabel>,
    actions: LabelsActions,
    message: UiText?,
    onMessageShown: () -> Unit,
    snackbar: SnackbarHostState,
    modifier: Modifier = Modifier,
    dialogSaves: DialogSaves = remember { DialogSaves() },
) {
    val messageText = message?.text()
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

    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(Spacing.screen)) {
        item(key = "top") { CardTop(null) }
        items(labels, key = { it.id }) { label ->
            OrganizeRow(label.name, builtIn = label.builtinKey != null, tag = "label-${label.id}", onEdit = { open(LabelDialog.Rename(label)) }) {
                Icon(LatticeIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "bottom") { CardBottom() }
        item(key = "add") {
            AddButton(
                stringResource(Res.string.labels_add_button),
                onClick = { open(LabelDialog.Add) },
                modifier = Modifier.testTag("labels-add").padding(top = Spacing.item),
            )
        }
    }

    when (val d = dialog) {
        null -> Unit

        LabelDialog.Add -> NameDialog(stringResource(Res.string.labels_add), "", messageText, onSave = { name ->
            actions.add(name, closer())
        }, onDismiss = ::close)

        is LabelDialog.Rename -> {
            val own = d.label.builtinKey == null
            NameDialog(
                stringResource(Res.string.labels_rename),
                d.label.name,
                messageText,
                onSave = { name -> actions.rename(d.label.id, name, closer()) },
                onDismiss = ::close,
                builtInNote = if (own) null else stringResource(Res.string.labels_builtin_note),
                onDelete = if (own) {
                    (
                        {
                            close()
                            open(LabelDialog.Delete(d.label))
                        }
                        )
                } else {
                    null
                },
                deleteTag = "label-delete-${d.label.id}",
            )
        }

        is LabelDialog.Delete -> ConfirmDialog(
            title = stringResource(Res.string.labels_delete_title, d.label.name),
            text = stringResource(Res.string.labels_delete_text),
            confirmText = stringResource(Res.string.delete),
            onConfirm = {
                actions.delete(d.label.id)
                close()
            },
            onDismiss = ::close,
        )
    }
}
