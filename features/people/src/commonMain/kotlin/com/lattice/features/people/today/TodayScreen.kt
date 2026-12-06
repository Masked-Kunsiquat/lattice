package com.lattice.features.people.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.reminders.DigestText
import com.lattice.core.data.reminders.TodayItem
import com.lattice.core.data.reminders.TodayPlan
import com.lattice.features.people.formatDate
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel

/** Today's reminders. Re-plans on every resume so the list is right after midnight. */
@Composable
fun TodayScreen(
    onOpenPerson: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TodayViewModel = koinViewModel(),
) {
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshDay()
        onPauseOrDispose { }
    }
    val plan by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    TodayContent(plan, viewModel, message, viewModel::clearMessage, onOpenPerson, onBack, modifier)
}

/** [plan] is null while loading. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayContent(
    plan: TodayPlan?,
    actions: TodayActions,
    message: String?,
    onMessageShown: () -> Unit,
    onOpenPerson: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            onMessageShown()
        }
    }
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        // The app's outer Scaffold already applies the system bar insets.
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Today") },
                navigationIcon = { TextButton(onClick = onBack, modifier = Modifier.testTag("today-back")) { Text("Back") } },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (plan != null && plan.items.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nothing today.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp).testTag("today-empty"),
                    )
                }
            }
            if (plan != null) {
                items(plan.items, key = { it.key }) { item ->
                    ItemRow(item, snoozedUntil = null, actions, onOpenPerson)
                }
                if (plan.snoozed.isNotEmpty()) {
                    item(key = "snoozed-header") {
                        Text(
                            "Snoozed",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp).testTag("today-snoozed"),
                        )
                    }
                    items(plan.snoozed, key = { "snoozed-" + it.first.key }) { (item, until) ->
                        ItemRow(item, snoozedUntil = until, actions, onOpenPerson)
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemRow(item: TodayItem, snoozedUntil: LocalDate?, actions: TodayActions, onOpenPerson: (Long) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().testTag("today-row-${item.key}")) {
        Column(
            modifier = Modifier.fillMaxWidth().clickable { onOpenPerson(item.personId) }
                .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                .testTag("today-open-${item.key}"),
        ) {
            Text(DigestText.line(item), style = MaterialTheme.typography.bodyLarge)
            if (snoozedUntil != null) {
                Text(
                    "until ${formatDate(snoozedUntil)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (snoozedUntil == null) {
                TextButton(onClick = { actions.snooze(item.key, 1) }, modifier = Modifier.testTag("snooze-1-${item.key}")) { Text("Tomorrow") }
                TextButton(onClick = { actions.snooze(item.key, 7) }, modifier = Modifier.testTag("snooze-7-${item.key}")) { Text("1 week") }
            } else {
                TextButton(onClick = { actions.unsnooze(item.key) }, modifier = Modifier.testTag("unsnooze-${item.key}")) { Text("Unsnooze") }
            }
        }
        HorizontalDivider()
    }
}
