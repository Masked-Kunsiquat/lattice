package com.lattice.features.insights

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.insights.resources.Res
import com.lattice.features.insights.resources.insights_hide_list
import com.lattice.features.insights.resources.insights_show_list
import org.jetbrains.compose.resources.stringResource

/** One item of a folded list: its label on the left, its number on the right. */
internal data class FoldedItem(val label: String, val value: String)

/**
 * "No clear difference" or "Not enough days yet": a [title] with the count that opens, on a tap, to
 * one item per line, so the rows that hold up lead the screen. With no items it reads [empty].
 */
@Composable
internal fun FoldedList(title: String, empty: String, items: List<FoldedItem>) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (items.isEmpty()) {
        Text(empty, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val toggle = stringResource(if (open) Res.string.insights_hide_list else Res.string.insights_show_list)
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = toggle) { open = !open }.padding(vertical = Spacing.tight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(if (open) LatticeIcons.ExpandMore else LatticeIcons.ChevronRight, contentDescription = null)
        }
        if (open) {
            Column(Modifier.padding(start = Spacing.item), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                for (item in items) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(item.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(item.value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
