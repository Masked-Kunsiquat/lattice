package com.lattice.features.journal.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.add_as_person
import com.lattice.features.journal.resources.add_people_text
import com.lattice.features.journal.resources.add_people_title
import com.lattice.features.journal.resources.not_now
import org.jetbrains.compose.resources.stringResource

/** Asks about each handle that matches nobody yet. The entry is already saved when this shows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UnknownHandlesSheet(
    handles: List<String>,
    adding: Set<String>,
    errors: Map<String, UiText>,
    onAdd: (String, String) -> Unit,
    onSkip: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val names = remember { mutableStateMapOf<String, String>() }
    val currentAdding by rememberUpdatedState(adding)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            // While a person is being added the sheet cannot be hidden (scrim, Back, drag): the dismissal would
            // be ignored by the view model and leave the sheet gone with the prompts still pending.
            confirmValueChange = { it != SheetValue.Hidden || currentAdding.isEmpty() },
        ),
    ) {
        Column(
            // Scrolls, so many handles with the keyboard up never push the buttons off screen.
            modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen).padding(
                bottom =
                    Spacing.screen + Spacing.item,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.screen),
        ) {
            Text(stringResource(Res.string.add_people_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(Res.string.add_people_text), style = MaterialTheme.typography.bodyMedium)
            handles.forEach { handle ->
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.item)) {
                    OutlinedTextField(
                        value = names[handle] ?: handle.replaceFirstChar { it.uppercase() },
                        onValueChange = { names[handle] = it },
                        label = { Text("@$handle") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                        Button(
                            onClick = { onAdd(handle, names[handle] ?: handle.replaceFirstChar { it.uppercase() }) },
                            enabled = handle !in adding,
                        ) {
                            Text(stringResource(Res.string.add_as_person))
                        }
                        TextButton(onClick = { onSkip(handle) }, enabled = handle !in adding) { Text(stringResource(Res.string.not_now)) }
                    }
                    errors[handle]?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}
