package com.lattice.features.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.components.CardEdge
import com.lattice.core.ui.components.TagChip
import com.lattice.core.ui.components.cardPart
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.built_in
import com.lattice.features.people.resources.rename
import org.jetbrains.compose.resources.stringResource

/**
 * One label or category in its card (#170): the name, a "Built-in" tag for a built-in, then
 * [trailing] (a ›, or the hide, show and drag controls). The row is one tap target, read as
 * "Rename", that opens the edit dialog; [actions] are its TalkBack actions (Move up, Move down).
 * The name takes the room the rest leaves, so it wraps before the controls are squeezed.
 */
@Composable
internal fun OrganizeRow(
    name: String,
    builtIn: Boolean,
    tag: String,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    actions: List<CustomAccessibilityAction> = emptyList(),
    trailing: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().cardPart(CardEdge.Middle)
            .testTag(tag)
            .clickable(role = Role.Button, onClickLabel = stringResource(Res.string.rename), onClick = onEdit)
            .semantics { if (actions.isNotEmpty()) customActions = actions }
            .heightIn(min = RowMinHeight)
            .padding(start = Spacing.screen, end = Spacing.item),
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = Spacing.item))
        if (builtIn) TagChip(stringResource(Res.string.built_in))
        trailing()
    }
}

/** A row is at least a touch target tall. */
private val RowMinHeight = 48.dp
