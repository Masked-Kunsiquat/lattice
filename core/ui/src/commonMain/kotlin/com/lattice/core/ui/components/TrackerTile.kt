package com.lattice.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected as selectedState
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.theme.Spacing

/**
 * A compact tile for one tracker: "[emoji] [label]" over an optional [detail] ("2 today"). [selected]
 * lights it and is read as selected; [onLongClick] is the reset gesture where a screen offers one.
 * With [onClick] null it is a picture of a tile (the board editor's preview): no click, not read
 * as a button. It knows nothing about tracker kinds; `trackerTileLabel` and `trackerTileDetail`
 * word one the check-in's way.
 */
@Composable
fun TrackerTile(
    emoji: String,
    label: String,
    detail: String? = null,
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            // One item for TalkBack, with or without a click.
            .semantics(mergeDescendants = true) {
                if (onClick != null) role = Role.Button
                selectedState = selected
            }
            .then(if (onClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick) else Modifier),
    ) {
        Column(Modifier.padding(horizontal = Spacing.item, vertical = Spacing.tight)) {
            Text("$emoji $label", style = MaterialTheme.typography.labelLarge)
            if (!detail.isNullOrBlank()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
