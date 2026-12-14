package com.lattice.features.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The Settings tab: links to the tracker board editor and to export/import. */
@Composable
fun SettingsScreen(
    onTrackerBoard: () -> Unit,
    onData: () -> Unit,
    onReminders: () -> Unit,
    onSuggestions: () -> Unit,
    onCategories: () -> Unit,
    onLabels: () -> Unit,
    modifier: Modifier = Modifier,
    /** True when automatic backups have stopped: the Data row says so instead of its usual subtitle. */
    backupsStopped: Boolean = false,
) {
    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
        SettingsRow("Tracker board", "Add, edit, reorder and archive trackers", onTrackerBoard)
        SettingsRow("Reminders", "Daily digest and check-in reminder", onReminders)
        SettingsRow("Suggestions", "Detail suggestions from entries, on this phone", onSuggestions)
        SettingsRow("People: Categories", "Detail categories on a person's page", onCategories)
        SettingsRow("People: Labels", "Relationship labels", onLabels)
        SettingsRow("Data", if (backupsStopped) "Backups stopped" else "Export or import everything", onData)
    }
}

@Composable
private fun SettingsRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(modifier = Modifier.padding(top = 12.dp))
    }
}
