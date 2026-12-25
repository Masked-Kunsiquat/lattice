package com.lattice.features.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.components.StatusLine
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.formatShortDate
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.faces.label
import com.lattice.features.settings.home.LabelsSummary
import com.lattice.features.settings.home.RemindersSummary
import com.lattice.features.settings.home.SettingsHomeUiState
import com.lattice.features.settings.home.SettingsHomeViewModel
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.licences_title
import com.lattice.features.settings.resources.settings_backup_first_soon
import com.lattice.features.settings.resources.settings_backup_folder_lost
import com.lattice.features.settings.resources.settings_backup_left_out
import com.lattice.features.settings.resources.settings_backup_off
import com.lattice.features.settings.resources.settings_backup_ok
import com.lattice.features.settings.resources.settings_backup_restore
import com.lattice.features.settings.resources.settings_backup_try_failed
import com.lattice.features.settings.resources.settings_backup_try_failed_never
import com.lattice.features.settings.resources.settings_backups_stopped
import com.lattice.features.settings.resources.settings_board_count
import com.lattice.features.settings.resources.settings_card_data
import com.lattice.features.settings.resources.settings_card_journal
import com.lattice.features.settings.resources.settings_card_reminders
import com.lattice.features.settings.resources.settings_categories_count
import com.lattice.features.settings.resources.settings_checkin_at
import com.lattice.features.settings.resources.settings_checkin_off
import com.lattice.features.settings.resources.settings_data_summary
import com.lattice.features.settings.resources.settings_digest_at
import com.lattice.features.settings.resources.settings_digest_off
import com.lattice.features.settings.resources.settings_digest_paused
import com.lattice.features.settings.resources.settings_labels_categories
import com.lattice.features.settings.resources.settings_labels_categories_summary
import com.lattice.features.settings.resources.settings_labels_more
import com.lattice.features.settings.resources.settings_licences_summary
import com.lattice.features.settings.resources.settings_mood_faces
import com.lattice.features.settings.resources.settings_mood_faces_summary
import com.lattice.features.settings.resources.settings_off
import com.lattice.features.settings.resources.settings_on
import com.lattice.features.settings.resources.settings_reminders
import com.lattice.features.settings.resources.settings_reminders_summary
import com.lattice.features.settings.resources.settings_stays_local
import com.lattice.features.settings.resources.settings_suggestions_summary
import com.lattice.features.settings.resources.settings_title
import com.lattice.features.settings.resources.settings_tracker_board
import com.lattice.features.settings.resources.settings_tracker_board_summary
import com.lattice.features.settings.resources.settings_two_parts
import com.lattice.features.settings.resources.settings_version
import com.lattice.features.settings.resources.suggestions_title
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The Settings tab: [viewModel]'s live subtitles over links to each page. The route refreshes it on resume. */
@Composable
fun SettingsScreen(
    viewModel: SettingsHomeViewModel,
    onTrackerBoard: () -> Unit,
    onLabelsAndCategories: () -> Unit,
    onReminders: () -> Unit,
    onSuggestions: () -> Unit,
    onData: () -> Unit,
    /** Opens the open-source licences (#134); null where the build carries no list, which hides the row. */
    onLicences: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Opens the mood faces page (#132); null where the choice is not stored, which hides the row. */
    onMoodFaces: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsState()
    SettingsContent(state, onTrackerBoard, onLabelsAndCategories, onReminders, onSuggestions, onData, onLicences, modifier, onMoodFaces)
}

/**
 * The Settings home (#168): "Your journal", "Reminders & suggestions" and "Data" cards, each row a
 * title over what it's set to now (or, until read, what the page is for), then the footer.
 */
@Composable
internal fun SettingsContent(
    state: SettingsHomeUiState,
    onTrackerBoard: () -> Unit,
    onLabelsAndCategories: () -> Unit,
    onReminders: () -> Unit,
    onSuggestions: () -> Unit,
    onData: () -> Unit,
    onLicences: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onMoodFaces: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.screen),
    ) {
        Text(stringResource(Res.string.settings_title), style = MaterialTheme.typography.headlineSmall)
        SectionCard(stringResource(Res.string.settings_card_journal)) {
            SettingsRow(stringResource(Res.string.settings_tracker_board), "board", onTrackerBoard) {
                Muted(
                    state.boardCount?.let { pluralStringResource(Res.plurals.settings_board_count, it, it) }
                        ?: stringResource(Res.string.settings_tracker_board_summary),
                )
            }
            SettingsRow(stringResource(Res.string.settings_labels_categories), "labels", onLabelsAndCategories) {
                Muted(labelsAndCategoriesText(state.labels, state.categoryCount))
            }
            onMoodFaces?.let {
                SettingsRow(stringResource(Res.string.settings_mood_faces), "faces", it) {
                    Muted(state.moodFaces?.label() ?: stringResource(Res.string.settings_mood_faces_summary))
                }
            }
        }
        SectionCard(stringResource(Res.string.settings_card_reminders)) {
            SettingsRow(stringResource(Res.string.settings_reminders), "reminders", onReminders) {
                Muted(state.reminders?.let { remindersText(it, state.today) } ?: stringResource(Res.string.settings_reminders_summary))
            }
            SettingsRow(stringResource(Res.string.suggestions_title), "suggestions", onSuggestions) {
                Muted(
                    when (state.suggestionsOn) {
                        true -> stringResource(Res.string.settings_on)
                        false -> stringResource(Res.string.settings_off)
                        null -> stringResource(Res.string.settings_suggestions_summary)
                    },
                )
            }
        }
        SectionCard(stringResource(Res.string.settings_card_data)) {
            SettingsRow(stringResource(Res.string.settings_backup_restore), "data", onData) { BackupSubtitle(state.backup, state.today) }
            onLicences?.let {
                SettingsRow(stringResource(Res.string.licences_title), "licences", it) { Muted(stringResource(Res.string.settings_licences_summary)) }
            }
        }
        Footer(state.version)
    }
}

/** "Family, Friend, Work · 4 categories" (#170): each part once read, both joined; neither read, the static line. */
@Composable
private fun labelsAndCategoriesText(labels: LabelsSummary?, categoryCount: Int?): String {
    val names = labels?.let {
        val joined = it.firstNames.joinToString(", ")
        if (it.more) stringResource(Res.string.settings_labels_more, joined) else joined
    }
    val count = categoryCount?.let { pluralStringResource(Res.plurals.settings_categories_count, it, it) }
    return when {
        names != null && count != null -> stringResource(Res.string.settings_two_parts, names, count)
        else -> names ?: count ?: stringResource(Res.string.settings_labels_categories_summary)
    }
}

@Composable
private fun remindersText(r: RemindersSummary, today: LocalDate): String {
    if (r.digestMinute == null && r.checkInMinute == null) return stringResource(Res.string.settings_off)
    val digest = when {
        r.digestMinute == null -> stringResource(Res.string.settings_digest_off)
        r.pausedUntil != null -> stringResource(Res.string.settings_digest_paused, formatShortDate(r.pausedUntil, today))
        else -> stringResource(Res.string.settings_digest_at, formatMinute(r.digestMinute))
    }
    val checkIn = r.checkInMinute?.let { stringResource(Res.string.settings_checkin_at, formatMinute(it)) }
        ?: stringResource(Res.string.settings_checkin_off)
    return stringResource(Res.string.settings_two_parts, digest, checkIn)
}

/** The backup row's state: a [StatusLine] while something is worth a colour, else muted words. */
@Composable
private fun BackupSubtitle(backup: BackupSummary?, today: LocalDate) {
    when (backup) {
        null -> Muted(stringResource(Res.string.settings_data_summary))

        BackupSummary.FolderLost -> StatusLine(StatusKind.Problem, stringResource(Res.string.settings_backup_folder_lost))

        is BackupSummary.Stopped -> StatusLine(StatusKind.Problem, stringResource(Res.string.settings_backups_stopped))

        is BackupSummary.LastTryFailed -> StatusLine(
            StatusKind.Attention,
            backup.lastBackup?.let { stringResource(Res.string.settings_backup_try_failed, formatShortDate(it.date, today)) }
                ?: stringResource(Res.string.settings_backup_try_failed_never),
        )

        is BackupSummary.PhotosLeftOut -> StatusLine(
            StatusKind.Attention,
            pluralStringResource(Res.plurals.settings_backup_left_out, backup.count, formatShortDate(backup.lastBackup.date, today), backup.count),
        )

        is BackupSummary.Ok -> StatusLine(StatusKind.Good, stringResource(Res.string.settings_backup_ok, formatShortDate(backup.lastBackup.date, today)))

        BackupSummary.FirstSoon -> Muted(stringResource(Res.string.settings_backup_first_soon))

        BackupSummary.Off -> Muted(stringResource(Res.string.settings_backup_off))
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * One link: [title] over [subtitle] and a decorative ›, one tap target read as a button. The text
 * takes the room the › leaves, so a long subtitle wraps instead of pushing the › off the row.
 */
@Composable
private fun SettingsRow(title: String, tag: String, onClick: () -> Unit, subtitle: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().testTag("settings-row-$tag").clickable(role = Role.Button, onClick = onClick).padding(vertical = Spacing.tight),
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            subtitle()
        }
        Icon(
            LatticeIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("settings-row-chevron"),
        )
    }
}

@Composable
private fun Footer(version: String?) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val style = MaterialTheme.typography.bodySmall
        val colour = MaterialTheme.colorScheme.onSurfaceVariant
        version?.let {
            Text(
                stringResource(Res.string.settings_version, it),
                style = style,
                color = colour,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("settings-version"),
            )
        }
        Text(stringResource(Res.string.settings_stays_local), style = style, color = colour, textAlign = TextAlign.Center)
    }
}
