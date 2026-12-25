package com.lattice.features.people.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.cancel
import com.lattice.features.people.resources.delete
import com.lattice.features.people.resources.detail
import com.lattice.features.people.resources.detail_delete_text
import com.lattice.features.people.resources.detail_delete_title
import com.lattice.features.people.resources.detail_open_entry
import com.lattice.features.people.resources.save
import org.jetbrains.compose.resources.stringResource

/**
 * Adds or edits a detail. The category chips move it between visible categories. [onDelete] is
 * null when adding; when set, Delete asks first. [onOpenEntry], set for a detail noted from an
 * entry, adds "Open entry".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailDialog(
    title: String,
    categories: List<DetailCategory>,
    initialCategoryId: Long,
    initialText: String,
    error: String?,
    onSave: (categoryId: Long, text: String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    onOpenEntry: (() -> Unit)? = null,
    saving: Boolean = false,
) {
    var text by rememberSaveable { mutableStateOf(initialText) }
    var categoryId by rememberSaveable { mutableLongStateOf(initialCategoryId) }
    var confirming by rememberSaveable { mutableStateOf(false) }

    if (confirming && onDelete != null) {
        ConfirmDialog(
            title = stringResource(Res.string.detail_delete_title),
            text = stringResource(Res.string.detail_delete_text, initialText),
            confirmText = stringResource(Res.string.delete),
            onConfirm = {
                confirming = false
                onDelete()
            },
            onDismiss = { confirming = false },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    readOnly = saving,
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(Res.string.detail)) },
                    modifier = Modifier.fillMaxWidth().testTag("detail-text"),
                )
                if (categories.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        categories.forEach { c ->
                            FilterChip(enabled = !saving, selected = c.id == categoryId, onClick = { categoryId = c.id }, label = { Text(c.name) })
                        }
                    }
                }
                if (onOpenEntry != null) {
                    // Leaving for the entry would drop typed changes: it waits until they are saved or undone.
                    TextButton(
                        onClick = onOpenEntry,
                        enabled = text == initialText && categoryId == initialCategoryId,
                        modifier = Modifier.testTag("detail-open-entry"),
                    ) {
                        Text(stringResource(Res.string.detail_open_entry))
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(categoryId, text) }, enabled = !saving) { Text(stringResource(Res.string.save)) } },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = {
                        confirming = true
                    }, enabled = !saving, modifier = Modifier.testTag("detail-delete")) { Text(stringResource(Res.string.delete)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            }
        },
    )
}
