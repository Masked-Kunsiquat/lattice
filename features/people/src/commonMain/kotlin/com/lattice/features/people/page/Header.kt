package com.lattice.features.people.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.model.PersonPage
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.ui.components.PersonFace
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.handles_also
import com.lattice.features.people.resources.label_add
import com.lattice.features.people.resources.label_add_chip
import com.lattice.features.people.resources.label_edit_action
import com.lattice.features.people.resources.link_chip
import com.lattice.features.people.resources.link_edit
import com.lattice.features.people.resources.link_open
import com.lattice.features.people.resources.person_archived
import com.lattice.features.people.resources.unlink
import org.jetbrains.compose.resources.stringResource

/**
 * The profile header (#129): the face, the name and `@handle`, other handles and "Archived", then
 * the label chips (each opens the labels dialog; "+ Label" when there are none) and the link chips
 * ("Jo's mom", with a chevron), whose menu opens Jo, edits the link or unlinks it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileHeader(
    page: PersonPage,
    labels: List<RelationshipLabel>,
    links: List<PersonLinkView>,
    onLabels: () -> Unit,
    onOpenPerson: (Long) -> Unit,
    onEditLink: (PersonLinkView) -> Unit,
    onUnlink: (PersonLinkView) -> Unit,
) {
    val primary = page.handles.firstOrNull { it.isPrimary } ?: page.handles.firstOrNull()
    val aliases = page.handles.filter { it != primary }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.item),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.tight),
    ) {
        PersonFace(page.person.displayName, personId = page.person.id, modifier = Modifier.padding(bottom = Spacing.tight))
        Text(page.person.displayName, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        primary?.let { Text("@${it.handle}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
        if (aliases.isNotEmpty()) {
            Text(
                stringResource(Res.string.handles_also, aliases.joinToString(", ") { "@${it.handle}" }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (page.person.archived) {
            Text(stringResource(Res.string.person_archived), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val editLabels = stringResource(Res.string.label_edit_action)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.item, Alignment.CenterHorizontally),
            modifier = Modifier.fillMaxWidth(),
        ) {
            labels.forEach { label ->
                SuggestionChip(
                    onClick = onLabels,
                    label = { Text(label.name) },
                    modifier = Modifier.testTag("person-label-${label.id}").semantics { onClick(label = editLabels) { onLabels(); true } },
                )
            }
            if (labels.isEmpty()) AddLabelChip(onLabels)
            links.forEach { link -> LinkChip(link, onOpenPerson, onEditLink, onUnlink) }
        }
    }
}

/** A dashed "+ Label" chip: the starting point for a person with no labels. */
@Composable
private fun AddLabelChip(onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outline
    val description = stringResource(Res.string.label_add)
    AssistChip(
        onClick = onClick,
        label = { Text(stringResource(Res.string.label_add_chip)) },
        leadingIcon = { Icon(LatticeIcons.Add, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
        border = null,
        modifier = Modifier.testTag("add-label").semantics { contentDescription = description }.drawBehind {
            // If the chip sits centred in a larger touch area, outline the chip, not the area.
            val chip = minOf(AssistChipDefaults.Height.toPx(), size.height)
            drawRoundRect(
                color = outline,
                topLeft = Offset(0f, (size.height - chip) / 2),
                size = Size(size.width, chip),
                cornerRadius = CornerRadius(8.dp.toPx()),
                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
            )
        },
    )
}

/** "Jo's mom" with a chevron: a menu to open Jo, edit the link or unlink (through its confirmation). */
@Composable
private fun LinkChip(
    link: PersonLinkView,
    onOpenPerson: (Long) -> Unit,
    onEdit: (PersonLinkView) -> Unit,
    onUnlink: (PersonLinkView) -> Unit,
) {
    var open by rememberSaveable(link.linkId) { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { open = true },
            // "Jo's child" on Sam's page when Jo is Sam's mom: the possessive takes what this person is to them.
            label = { Text(stringResource(Res.string.link_chip, link.otherName, link.personIs)) },
            trailingIcon = { Icon(LatticeIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
            modifier = Modifier.testTag("person-link-${link.linkId}"),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.link_open, link.otherName)) },
                onClick = { open = false; onOpenPerson(link.otherId) },
                modifier = Modifier.testTag("link-open-${link.linkId}"),
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.link_edit)) },
                onClick = { open = false; onEdit(link) },
                modifier = Modifier.testTag("link-edit-${link.linkId}"),
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.unlink)) },
                onClick = { open = false; onUnlink(link) },
                modifier = Modifier.testTag("link-unlink-${link.linkId}"),
            )
        }
    }
}
