package com.lattice.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.theme.Spacing

/**
 * A [StatusLine] on its own card, bordered in the [kind]'s colour, with an optional trailing
 * [action] (a text button): a state that stands above a page's cards, such as Reminders'
 * "Notifications are off" or the Data screen's unfinished photo recovery (#171). The text takes
 * the room the action leaves, so the action keeps its width at large text sizes.
 */
@Composable
fun StatusCard(
    kind: StatusKind,
    text: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, kind.colour()),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(
                start = Spacing.screen,
                end = if (action != null) Spacing.tight else Spacing.screen,
                top = if (action != null) Spacing.tight else Spacing.screen,
                bottom = if (action != null) Spacing.tight else Spacing.screen,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.item),
        ) {
            StatusLine(kind, text, Modifier.weight(1f))
            action?.invoke()
        }
    }
}
