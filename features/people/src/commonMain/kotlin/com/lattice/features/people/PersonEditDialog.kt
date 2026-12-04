package com.lattice.features.people

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult

/** Why an add or edit was rejected. */
sealed interface EditError {
    data object InvalidName : EditError
    data object InvalidHandle : EditError
    data object HandleTaken : EditError
    data object Other : EditError
}

private fun isTokenName(s: String) = s.isNotEmpty() && s.all { it.isLetterOrDigit() || it == '_' }

/** The checks the user can fix locally; the repository then only rejects a taken handle. */
internal fun validateEdit(name: String, handle: String): EditError? = when {
    name.isBlank() -> EditError.InvalidName
    !isTokenName(handle.trim().removePrefix("@")) -> EditError.InvalidHandle
    else -> null
}

/** Maps a repository result: the only input it rejects after [validateEdit] is a taken handle. */
internal fun DataResult<*>.editErrorOrNull(): EditError? = when (this) {
    is DataResult.Success -> null
    is DataResult.Error -> if (throwable is AppError.ValidationError.InvalidInput) EditError.HandleTaken else EditError.Other
    DataResult.Loading -> null
}

private fun EditError.message(): String = when (this) {
    EditError.InvalidName -> "Enter a name."
    EditError.InvalidHandle -> "Use letters, digits and _ only."
    EditError.HandleTaken -> "That handle is already taken."
    EditError.Other -> "Could not save. Try again."
}

/**
 * Add or edit a person. The handle follows the name until the user types in it (an edit starts
 * with the handle already "edited", so it is never overwritten).
 */
@Composable
fun PersonEditDialog(
    title: String,
    initialName: String,
    initialHandle: String,
    error: EditError?,
    onChange: () -> Unit,
    onSave: (name: String, handle: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var handle by rememberSaveable { mutableStateOf(initialHandle) }
    var handleEdited by rememberSaveable { mutableStateOf(initialHandle.isNotEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        if (!handleEdited) handle = suggestHandle(it)
                        onChange()
                    },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = error == EditError.InvalidName,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = handle,
                    onValueChange = {
                        handle = it
                        handleEdited = true
                        onChange()
                    },
                    label = { Text("Handle") },
                    prefix = { Text("@") },
                    singleLine = true,
                    isError = error == EditError.InvalidHandle || error == EditError.HandleTaken,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                error?.let {
                    Text(
                        it.message(),
                        color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, handle) }, enabled = name.isNotBlank() && handle.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
