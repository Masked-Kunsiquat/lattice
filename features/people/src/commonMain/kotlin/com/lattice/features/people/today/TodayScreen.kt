package com.lattice.features.people.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.reminders.DateItem
import com.lattice.core.data.reminders.DateMath
import com.lattice.core.data.reminders.DigestText
import com.lattice.core.data.reminders.TodayItem
import com.lattice.core.data.reminders.TodayPlan
import com.lattice.core.data.reminders.TouchItem
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.components.FoldButton
import com.lattice.core.ui.components.PersonFace
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.formatShortDate
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.date_turns
import com.lattice.features.people.resources.date_years
import com.lattice.features.people.resources.today_check_in_with
import com.lattice.features.people.resources.today_date_headline
import com.lattice.features.people.resources.today_every_week
import com.lattice.features.people.resources.today_every_weeks
import com.lattice.features.people.resources.today_gift_ideas
import com.lattice.features.people.resources.today_last_with
import com.lattice.features.people.resources.today_no_checkins
import com.lattice.features.people.resources.today_nothing
import com.lattice.features.people.resources.today_opener
import com.lattice.features.people.resources.today_snooze_label
import com.lattice.features.people.resources.today_snooze_tomorrow
import com.lattice.features.people.resources.today_snooze_week
import com.lattice.features.people.resources.today_snoozed_count
import com.lattice.features.people.resources.today_title
import com.lattice.features.people.resources.today_touch_headline
import com.lattice.features.people.resources.today_unsnooze
import com.lattice.features.people.resources.today_until
import com.lattice.features.people.resources.today_when_in_days
import com.lattice.features.people.resources.today_when_on
import com.lattice.features.people.resources.today_when_today
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * Today's reminders: one card per reminder. Re-plans on every resume so the list is right after
 * midnight. [onCheckIn] only opens a check-in with that person marked "with"; nothing is written here.
 */
@Composable
fun TodayScreen(
    onOpenPerson: (Long) -> Unit,
    onCheckIn: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TodayViewModel = koinViewModel(),
) {
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshDay()
        onPauseOrDispose { }
    }
    val view by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    // While loading nothing is shown, so the placeholder day is never read.
    TodayContent(
        view?.plan, view?.today ?: LocalDate.fromEpochDays(0), viewModel, message, viewModel::clearMessage,
        onOpenPerson, onCheckIn, onBack, modifier,
    )
}

/** [plan] is null while loading; [today] is the day it is for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayContent(
    plan: TodayPlan?,
    today: LocalDate,
    actions: TodayActions,
    message: UiText?,
    onMessageShown: () -> Unit,
    onOpenPerson: (Long) -> Unit,
    onCheckIn: (personId: Long) -> Unit,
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
    var snoozedOpen by rememberSaveable { mutableStateOf(false) }
    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.today_title),
        onBack = onBack,
        backTag = "today-back",
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.item),
        ) {
            if (plan != null) {
                if (plan.items.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(stringResource(Res.string.today_nothing), modifier = Modifier.testTag("today-empty"))
                    }
                }
                items(plan.items, key = { it.key }) { item ->
                    DueCard(item, today, actions, onOpenPerson, onCheckIn)
                }
                if (plan.snoozed.isNotEmpty()) {
                    item(key = "snoozed-fold") {
                        FoldButton(
                            pluralStringResource(Res.plurals.today_snoozed_count, plan.snoozed.size, plan.snoozed.size),
                            open = snoozedOpen,
                            onToggle = { snoozedOpen = !snoozedOpen },
                            modifier = Modifier.testTag("today-snoozed"),
                        )
                    }
                    if (snoozedOpen) {
                        items(plan.snoozed, key = { "snoozed-" + it.first.key }) { (item, until) ->
                            SnoozedRow(item, until, today, actions, onOpenPerson)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DueCard(item: TodayItem, today: LocalDate, actions: TodayActions, onOpenPerson: (Long) -> Unit, onCheckIn: (Long) -> Unit) {
    // The outer wrapper carries one tag and the clickable card the other: a Modifier holds only one testTag.
    Column(modifier = Modifier.fillMaxWidth().testTag("today-row-${item.key}")) {
        SectionCard(
            title = null,
            onClick = { onOpenPerson(item.personId) },
            modifier = Modifier.testTag("today-open-${item.key}"),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.screen), verticalAlignment = Alignment.Top) {
                PersonFace(item.name(), personId = item.personId, size = 40.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                    Text(item.headline(), style = MaterialTheme.typography.titleSmall)
                    for (line in item.lines(today)) {
                        Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (item is TouchItem) {
                FilledTonalButton(onClick = { onCheckIn(item.personId) }, modifier = Modifier.testTag("today-checkin-${item.key}")) {
                    Text(stringResource(Res.string.today_check_in_with, item.personName))
                }
            }
            // Wraps with large text: in a Row the last button would be squeezed to nothing.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.tight), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.today_snooze_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {
                    actions.snooze(item.key, 1)
                }, modifier = Modifier.testTag("snooze-1-${item.key}")) { Text(stringResource(Res.string.today_snooze_tomorrow)) }
                TextButton(onClick = {
                    actions.snooze(item.key, 7)
                }, modifier = Modifier.testTag("snooze-7-${item.key}")) { Text(stringResource(Res.string.today_snooze_week)) }
            }
        }
    }
}

@Composable
private fun SnoozedRow(item: TodayItem, until: LocalDate, today: LocalDate, actions: TodayActions, onOpenPerson: (Long) -> Unit) {
    // One testTag per Modifier: the wrapper is the row, the clickable inside it the open target.
    Column(modifier = Modifier.fillMaxWidth().testTag("today-row-${item.key}")) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onOpenPerson(item.personId) }.testTag("today-open-${item.key}"),
            horizontalArrangement = Arrangement.spacedBy(Spacing.item),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PersonFace(item.name(), personId = item.personId, size = 32.dp)
            Column(Modifier.weight(1f)) {
                Text(item.headline(), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(Res.string.today_until, formatShortDate(until, today)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { actions.unsnooze(item.key) }, modifier = Modifier.testTag("unsnooze-${item.key}")) {
                Text(stringResource(Res.string.today_unsnooze))
            }
        }
    }
}

private fun TodayItem.name(): String = when (this) {
    is DateItem -> personName
    is TouchItem -> personName
}

/** The card's first line: "🎂 Sam's birthday", "Stay in touch with Alex". */
@Composable
private fun TodayItem.headline(): String = when (this) {
    is DateItem -> {
        val prefix = if (DateMath.isBirthday(label)) "🎂 " else ""
        prefix + stringResource(Res.string.today_date_headline, personName, DigestText.labelInLine(label))
    }

    is TouchItem -> stringResource(Res.string.today_touch_headline, personName)
}

/** The muted lines under the headline. */
@Composable
private fun TodayItem.lines(today: LocalDate): List<String> = when (this) {
    is DateItem -> {
        val whenText = when {
            daysUntil < 0 -> stringResource(Res.string.today_when_on, formatShortDate(on, today))
            daysUntil == 0 -> stringResource(Res.string.today_when_today)
            else -> pluralStringResource(Res.plurals.today_when_in_days, daysUntil, daysUntil)
        }
        val age = turns?.let {
            if (DateMath.isBirthday(label)) pluralStringResource(Res.plurals.date_turns, it, it) else pluralStringResource(Res.plurals.date_years, it, it)
        }
        listOfNotNull(
            listOfNotNull(whenText, age).joinToString(" · "),
            giftIdeas.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.today_gift_ideas, it.joinToString(", ")) },
        )
    }

    is TouchItem -> {
        val every = if (everyWeeks == 1) {
            stringResource(Res.string.today_every_week)
        } else {
            pluralStringResource(Res.plurals.today_every_weeks, everyWeeks, everyWeeks)
        }
        val last = lastWith?.let { stringResource(Res.string.today_last_with, formatShortDate(it, today)) }
            ?: stringResource(Res.string.today_no_checkins)
        listOfNotNull(
            "$every · $last",
            opener?.let { stringResource(Res.string.today_opener, it) },
        )
    }
}
