package com.lattice.features.journal.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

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

/**
 * A day's mark in the week strip: its [face] (nearest the mean, a tie going to the day's last mood) and
 * one of [slices] per entry with a mood, oldest first (never empty); or a dot for entries without a
 * mood. No entries, no mark.
 */
sealed interface DayMark {
    data class Mood(val face: Face, val slices: List<Face>) : DayMark

    data object Plain : DayMark
}

class TimelineViewModel(journal: JournalRepository, private val clock: AppClock) : ViewModel() {
    private val dayCheck = MutableStateFlow(0)

    /**
     * Today's date, for the strip and the "Today" heading: read again on resume ([refreshDay]) and,
     * while the screen collects it, at each midnight and at least every minute ([untilDayCheck]).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val today: StateFlow<LocalDate> = dayCheck.transformLatest {
        while (true) {
            emit(clock.today())
            delay(untilDayCheck(clock.now(), clock.timeZone()))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), clock.today())

    /** Reads today's date again (the screen calls it on resume): the day may have changed. */
    fun refreshDay() = dayCheck.update { it + 1 }

    val state: StateFlow<TimelineUiState> = combine(journal.timeline(), journal.handleNames()) { items, names ->
        val days = groupByDay(items)
        TimelineUiState(
            days = days,
            loaded = true,
            zone = clock.timeZone(),
            names = names,
            marks = days.associate { day -> day.date to markOf(day) },
            firstDay = days.lastOrNull()?.date,
        )
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimelineUiState())
}

/** The strip's mark for [day]: items are newest first, so the slices are read oldest first and the last mood is the first found. */
/**
 * How long the day loop sleeps from [now]: until the next midnight in [zone], at most a minute (so a
 * clock or zone change shows while the screen stays open) and at least 50 ms (so it can't spin).
 */
internal fun untilDayCheck(now: Instant, zone: TimeZone): Duration {
    val midnight = now.toLocalDateTime(zone).date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    return (midnight - now).coerceIn(50.milliseconds, 1.minutes)
}

private fun markOf(day: DaySection): DayMark {
    val average = day.averageValence ?: return DayMark.Plain
    val valences = day.items.mapNotNull { it.mood?.valence }
    return DayMark.Mood(Face.ofDay(average, valences.first()), valences.reversed().map(Face::nearest))
}

/** Groups by local date, newest day first; items within a day keep the repository's newest-first order. */
internal fun groupByDay(items: List<TimelineItem>): List<DaySection> =
    items.groupBy { it.localDate }
        .map { (date, day) ->
            val valences = day.mapNotNull { it.mood?.valence }
            DaySection(date, if (valences.isEmpty()) null else valences.average(), day)
        }
        .sortedByDescending { it.date }
