package com.lattice.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import com.lattice.core.ui.theme.Spacing

/**
 * A number at a glance: [value] over its [caption] ("Yesterday" / "Last with"), one item that reads
 * [description] ("Last with: Yesterday") and does [onClick]. Tiles in a row share the width; give
 * the row `height(IntrinsicSize.Min)` and each tile `fillMaxHeight()` to keep them one height.
 */
@Composable
fun StatTile(
    value: String,
    caption: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    valueColor: Color = Color.Unspecified,
    description: String = "$caption: $value",
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick {
                    onClick()
                    true
                }
            },
    ) {
        Column(
            Modifier.padding(horizontal = Spacing.item, vertical = Spacing.item + Spacing.tight),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.tight),
        ) {
            // A long value ("12 months ago") wraps in a narrow tile; it is never cut off.
            Text(value, style = MaterialTheme.typography.titleLarge, color = valueColor, textAlign = TextAlign.Center)
            Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}
