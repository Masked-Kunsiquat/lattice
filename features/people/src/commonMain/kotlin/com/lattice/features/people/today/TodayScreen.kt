package com.lattice.features.people.today

import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.features.people.formatDate
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.today_nothing
import com.lattice.features.people.resources.today_snoozed
import com.lattice.features.people.resources.today_title
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.people.resources.today_snoozed_until
import com.lattice.features.people.resources.today_snooze_tomorrow
import com.lattice.features.people.resources.today_snooze_week
import com.lattice.features.people.resources.today_unsnooze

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
    message: UiText?,
    onMessageShown: () -> Unit,
    onOpenPerson: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val messageText = message?.text()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(messageText) {
        if (messageText != null) {
            snackbar.showSnackbar(messageText)
            onMessageShown()
        }
    }
    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.today_title),
        onBack = onBack,
        backTag = "today-back",
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (plan != null && plan.items.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        stringResource(Res.string.today_nothing),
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
                            stringResource(Res.string.today_snoozed),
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
                    stringResource(Res.string.today_snoozed_until, formatDate(snoozedUntil)),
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
                TextButton(onClick = { actions.snooze(item.key, 1) }, modifier = Modifier.testTag("snooze-1-${item.key}")) { Text(stringResource(Res.string.today_snooze_tomorrow)) }
                TextButton(onClick = { actions.snooze(item.key, 7) }, modifier = Modifier.testTag("snooze-7-${item.key}")) { Text(stringResource(Res.string.today_snooze_week)) }
            } else {
                TextButton(onClick = { actions.unsnooze(item.key) }, modifier = Modifier.testTag("unsnooze-${item.key}")) { Text(stringResource(Res.string.today_unsnooze)) }
            }
        }
        HorizontalDivider()
    }
}
