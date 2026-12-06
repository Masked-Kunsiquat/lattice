package com.lattice.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

internal fun formatPauseDate(date: LocalDate): String = "${MONTHS[date.month.ordinal]} ${date.day}, ${date.year}"

/** 1140 -> "7:00 PM". */
internal fun formatMinute(minute: Int): String {
    val h = minute / 60
    val m = minute % 60
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "$h12:${m.toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"}"
}

/** The Reminders page. [notifications] is null where there is no permission to ask (access counts as granted). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(
    notifications: NotificationAccess?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val access = notifications ?: AlwaysGrantedNotifications
    val viewModel: RemindersViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The access object belongs to the current Activity, so it stays here and never enters the ViewModel.
    val currentAccess by rememberUpdatedState(access)
    // Back from system settings: the permission may have changed.
    LifecycleResumeEffect(Unit) {
        viewModel.refreshAccess(currentAccess.isGranted())
        onPauseOrDispose { }
    }
    LaunchedEffect(state.requestPermission) {
        if (state.requestPermission) {
            viewModel.requestHandled()
            currentAccess.request { viewModel.onAccessResult(it) }
        }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val m = state.message ?: return@LaunchedEffect
        // Acknowledge only once shown: clearing first would change this key and cancel the snackbar.
        snackbar.showSnackbar(m)
        viewModel.messageShown()
    }
    RemindersContent(state, viewModel, onBack, modifier, onOpenSettings = { currentAccess.openSystemSettings() }, snackbar = snackbar)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersContent(
    state: RemindersUiState,
    actions: RemindersActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Reminders") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
    ) { padding ->
        if (state.loadError) {
            Column(
                modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp).testTag("reminders-load-error"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Couldn't read reminder settings.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = actions::retryLoad) { Text("Retry") }
            }
            return@Scaffold
        }
        // No controls until the stored values are in: the defaults (7:00 PM) could be saved over
        // the real ones by mistake.
        if (!state.loaded) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.testTag("reminders-loading"))
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.notificationsOff) {
                Row(
                    modifier = Modifier.fillMaxWidth().testTag("notifications-off"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Notifications are off for Lattice", style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onOpenSettings) { Text("Open settings") }
                }
                HorizontalDivider()
            }

            SwitchRow("Daily digest", "digest-switch", state.digestEnabled, actions::setDigestEnabled)
            TimeRow("digest-time", "Digest time", state.digestMinute, actions::setDigestMinute)

            Text("Pause the digest", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { actions.pauseDays(1) }) { Text("1 day") }
                OutlinedButton(onClick = { actions.pauseDays(7) }) { Text("1 week") }
                OutlinedButton(onClick = actions::resume) { Text("Resume") }
            }
            state.pausedUntil?.let {
                Text(
                    "Paused until ${formatPauseDate(it)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("paused-until"),
                )
            }
            HorizontalDivider()

            SwitchRow("Check-in reminder", "checkin-switch", state.checkInEnabled, actions::setCheckInEnabled)
            TimeRow("checkin-time", "Check-in reminder time", state.checkInMinute, actions::setCheckInMinute)
        }
    }
}

/** One toggleable row: the label and the switch are a single accessibility node, named by [label]. */
@Composable
private fun SwitchRow(label: String, tag: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
/** [name] tells the two time rows apart for a screen reader ("Digest time, 7:00 PM") and titles the picker. */
private fun TimeRow(tag: String, name: String, minute: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val time = formatMinute(minute)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("Time", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.clearAndSetSemantics { })
        TextButton(
            onClick = { open = true },
            modifier = Modifier.testTag(tag).semantics { contentDescription = "$name, $time" },
        ) { Text(time) }
    }
    if (open) {
        val picker = rememberTimePickerState(initialHour = minute / 60, initialMinute = minute % 60, is24Hour = false)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(name) },
            text = { TimePicker(state = picker) },
            confirmButton = {
                TextButton(onClick = { onPick(picker.hour * 60 + picker.minute); open = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}
