package com.lattice.features.people

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.lattice.core.data.repository.isTokenName
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.cancel
import com.lattice.features.people.resources.edit_error_handle
import com.lattice.features.people.resources.edit_error_handle_taken
import com.lattice.features.people.resources.edit_error_name
import com.lattice.features.people.resources.edit_error_other
import com.lattice.features.people.resources.handle
import com.lattice.features.people.resources.name
import com.lattice.features.people.resources.save
import org.jetbrains.compose.resources.stringResource

/** Why an add or edit was rejected. */
sealed interface EditError {
    data object InvalidName : EditError
    data object InvalidHandle : EditError
    data object HandleTaken : EditError
    data object Other : EditError
}

/** A quick pre-check for the fields; the repository stays the authority and reports a taken handle. */
internal fun validateEdit(name: String, handle: String): EditError? = when {
    name.isBlank() -> EditError.InvalidName
    !isTokenName(handle.trim().removePrefix("@")) -> EditError.InvalidHandle
    else -> null
}

/** Maps a repository result: [AppError.ValidationError.HandleTaken] is a taken handle, anything else is [EditError.Other]. */
internal fun DataResult<*>.editErrorOrNull(): EditError? = when (this) {
    is DataResult.Success -> null
    is DataResult.Error -> if (throwable is AppError.ValidationError.HandleTaken) EditError.HandleTaken else EditError.Other
    DataResult.Loading -> null
}

@Composable
private fun EditError.message(): String = when (this) {
    EditError.InvalidName -> stringResource(Res.string.edit_error_name)
    EditError.InvalidHandle -> stringResource(Res.string.edit_error_handle)
    EditError.HandleTaken -> stringResource(Res.string.edit_error_handle_taken)
    EditError.Other -> stringResource(Res.string.edit_error_other)
}

/**
 * Add or edit a person. While [saving], nothing in it can change and Save waits; Cancel still works. The handle follows the name until the user types in it (an edit starts
 * with the handle already "edited", so it is never overwritten; [handleFollowsName] says otherwise for a new
 * person whose name is filled in).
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
    saving: Boolean = false,
    handleFollowsName: Boolean = initialHandle.isEmpty(),
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var handle by rememberSaveable { mutableStateOf(initialHandle) }
    var handleEdited by rememberSaveable { mutableStateOf(!handleFollowsName) }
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
                    label = { Text(stringResource(Res.string.name)) },
                    singleLine = true,
                    isError = error == EditError.InvalidName,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    readOnly = saving,
                    modifier = Modifier.fillMaxWidth().testTag("person-name"),
                )
                OutlinedTextField(
                    value = handle,
                    onValueChange = {
                        handle = it
                        handleEdited = true
                        onChange()
                    },
                    label = { Text(stringResource(Res.string.handle)) },
                    prefix = { Text("@") },
                    singleLine = true,
                    isError = error == EditError.InvalidHandle || error == EditError.HandleTaken,
                    readOnly = saving,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("person-handle"),
                )
                error?.let {
                    Text(
                        it.message(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(name, handle)
            }, enabled = !saving && name.isNotBlank() && handle.isNotBlank()) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
