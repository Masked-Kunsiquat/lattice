package com.lattice.features.journal.form

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconToggleButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.ContactMode
import com.lattice.core.ui.components.PersonFace
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.contact_call
import com.lattice.features.journal.resources.contact_in_person
import com.lattice.features.journal.resources.contact_messages
import com.lattice.features.journal.resources.contact_mode_description
import com.lattice.features.journal.resources.form_someone_else
import com.lattice.features.journal.resources.form_who_with
import org.jetbrains.compose.resources.stringResource

/** "Who were you with?": the only part of the form that writes contact. [onPickPeople] opens the people picker. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PeopleCard(state: EntryFormUiState, actions: EntryFormActions, onPickPeople: () -> Unit) {
    SectionCard(title = stringResource(Res.string.form_who_with)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.tight), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
            state.people.forEach { person ->
                FilterChip(selected = person.selected, onClick = { actions.toggleWith(person.id) }, label = { Text(person.name) })
            }
            AssistChip(
                onClick = onPickPeople,
                enabled = state.editable,
                label = { Text(stringResource(Res.string.form_someone_else)) },
                modifier = Modifier.testTag("people-open-picker"),
            )
        }
        state.people.filter { it.selected }.forEach { person ->
            ContactModeRow(person, onMode = { actions.setMode(person.id, it) })
        }
    }
}

/**
 * How contact with one marked person was made, on one line (#199): their face, the name with the chosen
 * mode's word under it, and an icon button per mode, in the same place on every row. All optional.
 */
@Composable
private fun ContactModeRow(person: PersonChip, onMode: (ContactMode?) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.tight),
        modifier = Modifier.fillMaxWidth().testTag("with-${person.id}"),
    ) {
        PersonFace(person.name, personId = person.id, size = 32.dp)
        Column(Modifier.weight(1f).padding(start = Spacing.tight)) {
            Text(person.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            person.mode?.let {
                Text(it.label(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ContactMode.entries.forEach { mode ->
            OutlinedIconToggleButton(
                checked = person.mode == mode,
                onCheckedChange = { onMode(if (person.mode == mode) null else mode) },
                modifier = Modifier.testTag("mode-${person.id}-${mode.name}"),
                // The chips' colors, so a chosen mode reads as a chosen person does.
                colors = IconButtonDefaults.outlinedIconToggleButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                border = if (person.mode == mode) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) { Icon(mode.icon(), contentDescription = stringResource(Res.string.contact_mode_description, person.name, mode.label())) }
        }
    }
}

@Composable
private fun ContactMode.icon() = when (this) {
    ContactMode.IN_PERSON -> LatticeIcons.InPerson
    ContactMode.CALL -> LatticeIcons.Call
    ContactMode.MESSAGES -> LatticeIcons.Messages
}

@Composable
private fun ContactMode.label() = when (this) {
    ContactMode.IN_PERSON -> stringResource(Res.string.contact_in_person)
    ContactMode.CALL -> stringResource(Res.string.contact_call)
    ContactMode.MESSAGES -> stringResource(Res.string.contact_messages)
}
