package com.lattice.features.insights

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lattice.core.ui.components.FoldedSection
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.insights.resources.Res
import com.lattice.features.insights.resources.insights_hide_list
import com.lattice.features.insights.resources.insights_show_list
import org.jetbrains.compose.resources.stringResource

/** One item of a folded list: its label on the left, its number on the right. */
internal data class FoldedItem(val label: String, val value: String)

/**
 * "No clear difference" or "Not enough days yet": a [title] with the count that opens, on a tap, to
 * one item per line (core/ui's [FoldedSection]), so the rows that hold up lead the screen. With no
 * items it reads [empty].
 */
@Composable
internal fun FoldedList(title: String, empty: String, items: List<FoldedItem>) {
    if (items.isEmpty()) {
        Text(empty, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    FoldedSection(
        title,
        openLabel = stringResource(Res.string.insights_show_list),
        closeLabel = stringResource(Res.string.insights_hide_list),
    ) {
        for (item in items) {
            Row(Modifier.fillMaxWidth().padding(start = Spacing.item)) {
                Text(item.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(item.value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
