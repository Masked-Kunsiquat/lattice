package com.lattice.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.fold_collapsed
import com.lattice.core.ui.resources.fold_expanded
import com.lattice.core.ui.theme.Spacing
import org.jetbrains.compose.resources.stringResource

/**
 * A [title] row with a trailing chevron that opens, on a tap, to [content] ("Given · 3", Insights'
 * "No clear difference"). Read as "Collapsed" or "Expanded"; [openLabel] and [closeLabel] say what
 * the tap does. Closed at first, and kept closed or open across recreation.
 */
@Composable
fun FoldedSection(
    title: String,
    modifier: Modifier = Modifier,
    openLabel: String? = null,
    closeLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (open) Res.string.fold_expanded else Res.string.fold_collapsed)
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = if (open) closeLabel else openLabel) { open = !open }
                .semantics { stateDescription = state }
                .padding(vertical = Spacing.tight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(if (open) LatticeIcons.ExpandMore else LatticeIcons.ChevronRight, contentDescription = null)
        }
        if (open) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.tight), content = content)
        }
    }
}
