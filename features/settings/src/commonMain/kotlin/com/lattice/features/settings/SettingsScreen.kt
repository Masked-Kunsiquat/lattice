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
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.settings_categories
import com.lattice.features.settings.resources.settings_categories_summary
import com.lattice.features.settings.resources.settings_labels
import com.lattice.features.settings.resources.settings_labels_summary
import com.lattice.features.settings.resources.settings_reminders
import com.lattice.features.settings.resources.settings_reminders_summary
import com.lattice.features.settings.resources.settings_suggestions_summary
import com.lattice.features.settings.resources.settings_title
import com.lattice.features.settings.resources.settings_tracker_board
import com.lattice.features.settings.resources.settings_tracker_board_summary
import com.lattice.features.settings.resources.suggestions_title
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.settings.resources.settings_backups_stopped
import com.lattice.features.settings.resources.settings_data
import com.lattice.features.settings.resources.settings_data_summary
import com.lattice.features.settings.resources.licences_title
import com.lattice.features.settings.resources.settings_licences_summary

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
    /** Opens the open-source licences (#134); null where the build carries no list, which hides the row. */
    onLicences: (() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(Res.string.settings_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
        SettingsRow(stringResource(Res.string.settings_tracker_board), stringResource(Res.string.settings_tracker_board_summary), onTrackerBoard)
        SettingsRow(stringResource(Res.string.settings_reminders), stringResource(Res.string.settings_reminders_summary), onReminders)
        SettingsRow(stringResource(Res.string.suggestions_title), stringResource(Res.string.settings_suggestions_summary), onSuggestions)
        SettingsRow(stringResource(Res.string.settings_categories), stringResource(Res.string.settings_categories_summary), onCategories)
        SettingsRow(stringResource(Res.string.settings_labels), stringResource(Res.string.settings_labels_summary), onLabels)
        SettingsRow(stringResource(Res.string.settings_data), if (backupsStopped) stringResource(Res.string.settings_backups_stopped) else stringResource(Res.string.settings_data_summary), onData)
        onLicences?.let { SettingsRow(stringResource(Res.string.licences_title), stringResource(Res.string.settings_licences_summary), it) }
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
