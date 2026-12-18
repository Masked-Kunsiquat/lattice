package com.lattice.features.insights

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.insights.InsightRows
import com.lattice.core.data.insights.InsightsData
import com.lattice.core.data.insights.InsightsRepository
import com.lattice.core.data.insights.Metric
import com.lattice.core.data.insights.Span
import com.lattice.core.data.insights.TrendPoint
import com.lattice.core.data.insights.buildRows
import com.lattice.core.data.insights.calendarYear
import com.lattice.core.data.insights.start
import com.lattice.core.data.insights.trend
import com.lattice.core.data.mood.Face
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.coroutines.CoroutineContext

private const val SPAN_KEY = "insights_span"
private const val METRIC_KEY = "insights_metric"
private const val YEAR_KEY = "insights_year"

/** What the tab shows: the choices (kept across process death) and the [view] they give. */
data class InsightsUiState(
    val span: Span = Span.YEAR,
    val metric: Metric = Metric.MOOD,
    val year: Int,
    val view: InsightsView = InsightsView.Loading,
)

sealed interface InsightsView {
    data object Loading : InsightsView

    /** No mood day yet. */
    data object Empty : InsightsView
    data object Failed : InsightsView

    /**
     * The list for [span] and [metric] ([from]..[to], also the search hand-off's dates), the calendar's
     * [year] and the trend. The screen labels the numbers with these, never with the state's newer
     * choices, so a recompute in flight never shows mood numbers under an energy title.
     */
    data class Ready(
        val span: Span,
        val metric: Metric,
        val year: Int,
        val rows: InsightRows,
        val from: LocalDate,
        val to: LocalDate,
        val years: IntRange,
        val calendar: Map<LocalDate, Face>,
        val trend: List<TrendPoint>,
    ) : InsightsView
}

/**
 * The Insights tab (#58). [refresh] reads all time once (the screen calls it each time the tab is
 * shown); span, metric and year changes recompute from what it read, off the main thread. Never logs
 * what it reads.
 */
class InsightsViewModel(
    private val handle: SavedStateHandle,
    private val repo: InsightsRepository,
    private val clock: AppClock,
    /** Where the statistics run, off the main thread; a test holds it to order a race. */
    private val computeContext: CoroutineContext = Dispatchers.Default,
) : ViewModel() {
    /** One read: all days from the first day with a mood or energy through [today]. */
    private class Loaded(val data: InsightsData, val firstDay: LocalDate, val today: LocalDate) {
        val years: IntRange = minOf(firstDay.year, today.year)..today.year
    }

    private val _state = MutableStateFlow(
        InsightsUiState(
            span = handle.get<String>(SPAN_KEY)?.let { name -> Span.entries.firstOrNull { it.name == name } } ?: Span.YEAR,
            metric = handle.get<String>(METRIC_KEY)?.let { name -> Metric.entries.firstOrNull { it.name == name } } ?: Metric.MOOD,
            year = handle.get<Int>(YEAR_KEY) ?: clock.today().year,
        ),
    )
    val state: StateFlow<InsightsUiState> = _state.asStateFlow()

    /** The year the owner picked; null follows the current year (so the calendar turns over at New Year). */
    private var pickedYear: Int? = handle.get<Int>(YEAR_KEY)
    private var loaded: Loaded? = null
    private var readJob: Job? = null
    private var computeJob: Job? = null

    /** Reads again; the view shown stays until the new one is ready. */
    fun refresh() {
        readJob?.cancel()
        computeJob?.cancel()
        if (loaded == null) _state.update { it.copy(view = InsightsView.Loading) }
        readJob = viewModelScope.launch {
            val today = clock.today()
            val first = when (val r = repo.firstInsightDay()) {
                is DataResult.Success -> r.data
                else -> return@launch fail()
            }
            if (first == null) {
                loaded = null
                computeJob?.cancel()
                _state.update { it.copy(view = InsightsView.Empty) }
                return@launch
            }
            val data = when (val r = repo.load(first, today)) {
                is DataResult.Success -> r.data
                else -> return@launch fail()
            }
            loaded = Loaded(data, first, today)
            recompute()
        }
    }

    fun setSpan(span: Span) {
        handle[SPAN_KEY] = span.name
        _state.update { it.copy(span = span) }
        recompute()
    }

    fun setMetric(metric: Metric) {
        handle[METRIC_KEY] = metric.name
        _state.update { it.copy(metric = metric) }
        recompute()
    }

    /** Shows [year] in the calendar, held to the years with data. */
    fun showYear(year: Int) {
        val y = loaded?.let { year.coerceIn(it.years) } ?: year
        pickedYear = y
        handle[YEAR_KEY] = y
        _state.update { it.copy(year = y) }
        recompute()
    }

    /** A computation from the older read must not replace this. */
    private fun fail() {
        loaded = null
        computeJob?.cancel()
        _state.update { it.copy(view = InsightsView.Failed) }
    }

    /** Computes the view for the current choices from what [refresh] read; a newer call wins. */
    private fun recompute() {
        val l = loaded ?: return
        computeJob?.cancel()
        computeJob = viewModelScope.launch {
            val choices = _state.value
            val year = (pickedYear ?: l.today.year).coerceIn(l.years)
            val view = withContext(computeContext) { compute(l, choices.span, choices.metric, year) }
            _state.update { it.copy(year = year, view = view) }
        }
    }

    private fun compute(l: Loaded, span: Span, metric: Metric, year: Int): InsightsView.Ready {
        val from = span.start(l.today, l.firstDay) ?: l.firstDay
        val inSpan = l.data.copy(days = l.data.days.filter { it.date in from..l.today })
        return InsightsView.Ready(
            span = span,
            metric = metric,
            year = year,
            rows = buildRows(inSpan, metric, span),
            from = from,
            to = l.today,
            years = l.years,
            calendar = calendarYear(l.data, year),
            trend = trend(l.data, span, l.today),
        )
    }
}
