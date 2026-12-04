package com.lattice.features.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.components.MoodFaces

/** The Journal start screen: a face row that starts a check-in. The timeline replaces the empty state later. */
@Composable
fun JournalHomeScreen(onFace: (Face) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        MoodFaces(selected = null, onSelect = onFace)
        Text(
            "Nothing here yet. Tap a face to check in.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
