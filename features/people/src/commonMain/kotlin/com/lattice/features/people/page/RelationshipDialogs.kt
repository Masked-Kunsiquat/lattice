package com.lattice.features.people.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.repository.LINK_SUGGESTIONS
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.cancel
import com.lattice.features.people.resources.labels_title
import com.lattice.features.people.resources.link_add
import com.lattice.features.people.resources.link_edit
import com.lattice.features.people.resources.link_is
import com.lattice.features.people.resources.link_nobody
import com.lattice.features.people.resources.link_title
import com.lattice.features.people.resources.manage_labels
import com.lattice.features.people.resources.save
import org.jetbrains.compose.resources.stringResource

/** A multi-select of every label; "Manage labels" leaves for the labels screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LabelsDialog(
    all: List<RelationshipLabel>,
    initial: Set<Long>,
    error: String?,
    onSave: (Set<Long>) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
    saving: Boolean = false,
) {
    var selected by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.labels_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    all.forEach { label ->
                        val on = label.id in selected
                        FilterChip(
                            enabled = !saving,
                            selected = on,
                            onClick = { selected = if (on) selected - label.id else selected + label.id },
                            label = { Text(label.name) },
                            modifier = Modifier.testTag("label-chip-${label.id}"),
                        )
                    }
                }
                TextButton(onClick = onManage, modifier = Modifier.testTag("labels-manage")) { Text(stringResource(Res.string.manage_labels)) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selected) }, enabled = !saving, modifier = Modifier.testTag("labels-save")) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * Adds a link (pick a person from [candidates], then the two labels) or edits [editing]'s labels.
 * The [LINK_SUGGESTIONS] chips fill both fields; the text stays free.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LinkDialog(
    personName: String,
    candidates: List<PersonSummary>,
    editing: PersonLinkView?,
    error: String?,
    onSave: (otherId: Long, otherIs: String, personIs: String) -> Unit,
    onDismiss: () -> Unit,
    saving: Boolean = false,
) {
    var other by rememberSaveable { mutableStateOf(editing?.let { it.otherId to it.otherName }) }
    var otherIs by rememberSaveable { mutableStateOf(editing?.otherIs.orEmpty()) }
    var personIs by rememberSaveable { mutableStateOf(editing?.personIs.orEmpty()) }
    val chosen = other

    if (chosen == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.link_title, personName)) },
            text = {
                Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (candidates.isEmpty()) {
                        Text(
                            stringResource(Res.string.link_nobody),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    candidates.forEach { person ->
                        Text(
                            person.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().testTag("link-person-${person.id}")
                                .clickable { other = person.id to person.displayName }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
        )
        return
    }

    val (otherId, otherName) = chosen
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) stringResource(Res.string.link_add, personName, otherName) else stringResource(Res.string.link_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LINK_SUGGESTIONS.forEach { (o, p) ->
                        SuggestionChip(
                            enabled = !saving,
                            onClick = {
                                otherIs = o
                                personIs = p
                            },
                            label = { Text("$o / $p") },
                            modifier = Modifier.testTag("link-suggestion-$o-$p"),
                        )
                    }
                }
                OutlinedTextField(
                    readOnly = saving,
                    value = otherIs,
                    onValueChange = { otherIs = it },
                    label = { Text(stringResource(Res.string.link_is, otherName, personName)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("link-other-is"),
                )
                OutlinedTextField(
                    readOnly = saving,
                    value = personIs,
                    onValueChange = { personIs = it },
                    label = { Text(stringResource(Res.string.link_is, personName, otherName)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("link-person-is"),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(otherId, otherIs, personIs)
            }, enabled = !saving, modifier = Modifier.testTag("link-save")) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = {
            Row { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } }
        },
    )
}
