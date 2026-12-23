package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.theme.Spacing

/** The bottom of a full-screen form: an optional error line over a pinned, full-width Save. */
@Composable
fun PinnedSaveBar(
    saveText: String,
    enabled: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    errorModifier: Modifier = Modifier,
    saveModifier: Modifier = Modifier,
) {
    Column(modifier) {
        if (error != null) {
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).then(errorModifier),
            )
        }
        Surface(color = MaterialTheme.colorScheme.background, tonalElevation = 2.dp) {
            Button(
                onClick = onSave,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.item)
                    .heightIn(min = 56.dp).then(saveModifier),
            ) { Text(saveText) }
        }
    }
}
