package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.lattice.core.ui.theme.Spacing

/**
 * The top row of a full-screen form: a Close text button, then [trailing] pushed to the end. [trailing] gets
 * the width Close leaves (never more), so a weighted child in it can give way before the row overflows.
 */
@Composable
fun FormHeader(
    closeText: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    closeModifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.tight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onClose, modifier = closeModifier) { Text(closeText) }
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
            content = trailing,
        )
    }
}
