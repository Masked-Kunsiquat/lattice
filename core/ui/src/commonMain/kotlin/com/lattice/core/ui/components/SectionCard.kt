package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.theme.Spacing

/**
 * A card that holds one part of a page: an optional [title] (a heading) and, when [onAdd] is set,
 * an add icon button read as [addDescription] (with [addModifier]; [addMenu] is composed beside it,
 * so a dropdown opened by [onAdd] anchors to the button), then [content]. With [onClick] the whole
 * card is one tap target. [trailing] is composed at the end of the title's row (a ⋮ menu).
 */
@Composable
fun SectionCard(
    title: String?,
    modifier: Modifier = Modifier,
    onAdd: (() -> Unit)? = null,
    addDescription: String? = null,
    addModifier: Modifier = Modifier,
    addMenu: @Composable () -> Unit = {},
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    val body: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(
                start = Spacing.screen,
                end = Spacing.screen,
                bottom = Spacing.screen,
                top = if (title != null ||
                    onAdd != null
                ) {
                    Spacing.tight
                } else {
                    Spacing.screen
                },
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.item),
        ) {
            if (title != null || onAdd != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f).semantics { if (title != null) heading() },
                    )
                    if (onAdd != null) {
                        Box {
                            IconButton(onClick = onAdd, modifier = addModifier) { Icon(LatticeIcons.Add, contentDescription = addDescription) }
                            addMenu()
                        }
                    }
                    trailing?.invoke()
                }
            }
            content()
        }
    }
    if (onClick != null) {
        OutlinedCard(onClick = onClick, modifier = modifier.fillMaxWidth(), colors = colors, content = body)
    } else {
        OutlinedCard(modifier = modifier.fillMaxWidth(), colors = colors, content = body)
    }
}
