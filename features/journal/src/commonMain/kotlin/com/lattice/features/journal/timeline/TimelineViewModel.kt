package com.lattice.features.journal.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    /** Each handle to its person's name, for showing tokens as names (#129). */
    val names: Map<String, String> = emptyMap(),
    /** The week strip's mark for each day with entries (#129). */
    val marks: Map<LocalDate, DayMark> = emptyMap(),
    /** The first day with an entry: the strip pages back to its week. */
    val firstDay: LocalDate? = null,
)

/** A day's mark in the week strip: its mean mood's face, or a dot for entries without a mood. No entries, no mark. */
sealed interface DayMark {
    data class Mood(val face: Face) : DayMark

    data object Plain : DayMark
}

class TimelineViewModel(journal: JournalRepository, private val clock: AppClock) : ViewModel() {
    /** Read at render time, so "Today" follows the clock rather than the last emission. */
    fun today(): LocalDate = clock.today()

    val state: StateFlow<TimelineUiState> = combine(journal.timeline(), journal.handleNames()) { items, names ->
        val days = groupByDay(items)
        TimelineUiState(
            days = days,
            loaded = true,
            zone = clock.timeZone(),
            names = names,
            marks = days.associate { day -> day.date to (day.averageValence?.let { DayMark.Mood(Face.nearest(it)) } ?: DayMark.Plain) },
            firstDay = days.lastOrNull()?.date,
        )
    }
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
