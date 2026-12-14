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

/**
 * Adds or edits a detail. The category chips move it between visible categories. [onDelete] is
 * null when adding; when set, Delete asks first.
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
) {
    var text by rememberSaveable { mutableStateOf(initialText) }
    var categoryId by rememberSaveable { mutableLongStateOf(initialCategoryId) }
    var confirming by rememberSaveable { mutableStateOf(false) }

    if (confirming && onDelete != null) {
        ConfirmDialog(
            title = "Delete this detail?",
            text = "“${initialText}” is removed from this page. Your entries stay as they are.",
            confirmText = "Delete",
            onConfirm = { confirming = false; onDelete() },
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
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Detail") },
                    modifier = Modifier.fillMaxWidth().testTag("detail-text"),
                )
                if (categories.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        categories.forEach { c ->
                            FilterChip(selected = c.id == categoryId, onClick = { categoryId = c.id }, label = { Text(c.name) })
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(categoryId, text) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = { confirming = true }, modifier = Modifier.testTag("detail-delete")) { Text("Delete") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
