package com.lattice.features.journal.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/** One calendar day of the timeline. [averageValence] is null when no item that day has a mood. */
data class DaySection(
    val date: LocalDate,
    val averageValence: Double?,
    val items: List<TimelineItem>,
)

/** [loaded] distinguishes "still reading" from a genuinely empty journal. */
data class TimelineUiState(
    val days: List<DaySection> = emptyList(),
    val loaded: Boolean = false,
    val zone: TimeZone = TimeZone.UTC,
)

class TimelineViewModel(journal: JournalRepository, private val clock: AppClock) : ViewModel() {
    /** Read at render time, so "Today" follows the clock rather than the last emission. */
    fun today(): LocalDate = clock.today()

    val state: StateFlow<TimelineUiState> = journal.timeline()
        .map { items -> TimelineUiState(days = groupByDay(items), loaded = true, zone = clock.timeZone()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimelineUiState())
}

/** Groups by local date, newest day first; items within a day keep the repository's newest-first order. */
internal fun groupByDay(items: List<TimelineItem>): List<DaySection> =
    items.groupBy { it.localDate }
        .map { (date, day) ->
            val valences = day.mapNotNull { it.mood?.valence }
            DaySection(date, if (valences.isEmpty()) null else valences.average(), day)
        }
        .sortedByDescending { it.date }
