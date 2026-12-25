package com.lattice.features.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.insights.InsightRow
import com.lattice.core.data.insights.MIN_DAYS
import com.lattice.core.data.insights.Metric
import com.lattice.core.data.insights.Span
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.insights.resources.Res
import com.lattice.features.insights.resources.insights_better_energy
import com.lattice.features.insights.resources.insights_better_mood
import com.lattice.features.insights.resources.insights_empty
import com.lattice.features.insights.resources.insights_energy
import com.lattice.features.insights.resources.insights_failed
import com.lattice.features.insights.resources.insights_footnote
import com.lattice.features.insights.resources.insights_mood
import com.lattice.features.insights.resources.insights_nothing_clear
import com.lattice.features.insights.resources.insights_span_90
import com.lattice.features.insights.resources.insights_span_all
import com.lattice.features.insights.resources.insights_span_year
import com.lattice.features.insights.resources.insights_thin_count
import com.lattice.features.insights.resources.insights_thin_have
import com.lattice.features.insights.resources.insights_thin_none
import com.lattice.features.insights.resources.insights_title
import com.lattice.features.insights.resources.insights_try_again
import com.lattice.features.insights.resources.insights_unclear_count
import com.lattice.features.insights.resources.insights_unclear_days
import com.lattice.features.insights.resources.insights_unclear_none
import com.lattice.features.insights.resources.insights_weekdays_hidden
import com.lattice.features.insights.resources.insights_worse_energy
import com.lattice.features.insights.resources.insights_worse_mood
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** The tab: reads again each time it is shown (#58). */
@Composable
internal fun InsightsScreen(onSearch: (SearchFilter) -> Unit, viewModel: InsightsViewModel = koinViewModel()) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    InsightsContent(
        state,
        onSpan = viewModel::setSpan,
        onMetric = viewModel::setMetric,
        onYear = viewModel::showYear,
        onSearch = onSearch,
        onRetry = viewModel::refresh,
    )
}

@Composable
internal fun InsightsContent(
    state: InsightsUiState,
    onSpan: (Span) -> Unit,
    onMetric: (Metric) -> Unit,
    onYear: (Int) -> Unit,
    onSearch: (SearchFilter) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.screen),
    ) {
        Text(stringResource(Res.string.insights_title), style = MaterialTheme.typography.headlineSmall)
        Choices(
            Span.entries,
            state.span,
            { span ->
                stringResource(
                    when (span) {
                        Span.D90 -> Res.string.insights_span_90
                        Span.YEAR -> Res.string.insights_span_year
                        Span.ALL -> Res.string.insights_span_all
                    },
                )
            },
            onSpan,
        )
        Choices(Metric.entries, state.metric, { stringResource(if (it == Metric.MOOD) Res.string.insights_mood else Res.string.insights_energy) }, onMetric)
        when (val view = state.view) {
            InsightsView.Loading -> Box(Modifier.fillMaxWidth().padding(Spacing.screen), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

            InsightsView.Empty -> EmptyState(stringResource(Res.string.insights_empty))

            InsightsView.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.insights_failed))
                TextButton(onClick = onRetry) { Text(stringResource(Res.string.insights_try_again)) }
            }

            is InsightsView.Ready -> Ready(view, onYear, onSearch)
        }
    }
}

@Composable
private fun <T> Choices(options: List<T>, selected: T, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onPick(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(label(option)) }
        }
    }
}

@Composable
private fun Ready(view: InsightsView.Ready, onYear: (Int) -> Unit, onSearch: (SearchFilter) -> Unit) {
    val colors = LocalMoodColors.current
    // Labels come from the view, which says what its numbers were computed for (not the newer choices).
    val mood = view.metric == Metric.MOOD
    Caveat()
    Section(
        if (mood) Res.string.insights_better_mood else Res.string.insights_better_energy,
        view.rows.better.filter {
            it.subject.isTracker()
        },
        view.metric,
        colors.goodInk,
        view,
        onSearch,
    )
    Section(
        if (mood) Res.string.insights_worse_mood else Res.string.insights_worse_energy,
        view.rows.worse.filter {
            it.subject.isTracker()
        },
        view.metric,
        colors.bad,
        view,
        onSearch,
    )
    // The weekdays have their own strip; with none (the 90-day view) a line says why.
    if (view.rows.weekdaysHidden) {
        Text(
            stringResource(Res.string.insights_weekdays_hidden),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        WeekdayStrip(view.rows, view.metric)
    }
    val unclear = view.rows.unclear.filter { it.subject.isTracker() }
    val thin = view.rows.thin.filter { it.subject.isTracker() }
    FoldedList(
        stringResource(Res.string.insights_unclear_count, unclear.size),
        stringResource(Res.string.insights_unclear_none),
        unclear.map { FoldedItem(it.subject.label(), pluralStringResource(Res.plurals.insights_unclear_days, it.withDays, it.withDays)) },
    )
    FoldedList(
        stringResource(Res.string.insights_thin_count, thin.size),
        stringResource(Res.string.insights_thin_none),
        thin.map { FoldedItem(it.subject.label(), stringResource(Res.string.insights_thin_have, it.have, MIN_DAYS)) },
    )
    HorizontalDivider()
    MoodCalendar(view.year, view.years, view.calendar, today = view.to, onYear)
    HorizontalDivider()
    TrendChart(view.span, view.trend)
}

/** Better or worse: a title, then the rows or "Nothing clear yet in this span.". Only tracker rows open search. */
@Composable
private fun Section(
    title: StringResource,
    rows: List<InsightRow>,
    metric: Metric,
    barColor: Color,
    view: InsightsView.Ready,
    onSearch: (SearchFilter) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.item)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        if (rows.isEmpty()) {
            Text(
                stringResource(Res.string.insights_nothing_clear),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for (row in rows) {
            val filter = row.searchFilter(view.from, view.to)
            RowCard(row, metric, barColor, onClick = filter?.let { f -> { onSearch(f) } })
        }
    }
}

/** The caveat, read before any claim: "Tends to go with" is not "causes" (the spec's words, unchanged). */
@Composable
private fun Caveat() {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Row(Modifier.fillMaxWidth().padding(Spacing.item), horizontalArrangement = Arrangement.spacedBy(Spacing.tight)) {
            Icon(LatticeIcons.Info, contentDescription = null)
            Text(stringResource(Res.string.insights_footnote), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
