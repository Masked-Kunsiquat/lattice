package com.lattice.features.journal.search

import androidx.compose.runtime.Composable
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.mood.Face
import com.lattice.core.data.search.MoodRange
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.TrackerCondition
import com.lattice.core.data.search.TrackerTest
import com.lattice.core.ui.components.formatTrackerValue
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.chip_a_tracker
import com.lattice.features.journal.resources.chip_tracker_at_least
import com.lattice.features.journal.resources.chip_tracker_not
import com.lattice.features.journal.resources.chip_tracker_under
import org.jetbrains.compose.resources.stringResource

/** Adds [id] as "either", or removes them if already there. */
internal fun SearchFilter.togglePerson(id: Long): SearchFilter =
    if (people.any { it.personId == id }) {
        copy(people = people.filterNot { it.personId == id })
    } else {
        copy(people = people + PersonFilter(id, PersonFilter.How.EITHER))
    }

internal fun SearchFilter.withHow(id: Long, how: PersonFilter.How): SearchFilter =
    copy(people = people.map { if (it.personId == id) it.copy(how = how) else it })

/** A range from the two ends picked; one end alone is that face only, none is no mood filter. Always low to high. */
internal fun SearchFilter.withMoodEnd(from: Face?, to: Face?): SearchFilter {
    val a = from ?: to
    val b = to ?: from
    return copy(mood = if (a == null || b == null) null else MoodRange(minOf(a, b), maxOf(a, b)))
}

/** Adds [c], replacing any condition already on the same tracker. */
internal fun SearchFilter.plusTracker(c: TrackerCondition): SearchFilter =
    copy(trackers = trackers.filterNot { it.trackerId == c.trackerId } + c)

internal fun SearchFilter.minusTracker(trackerId: Long): SearchFilter =
    copy(trackers = trackers.filterNot { it.trackerId == trackerId })

internal fun SearchFilter.togglePlace(p: String): SearchFilter = copy(places = if (p in places) places - p else places + p)

internal fun SearchFilter.toggleContext(c: String): SearchFilter = copy(contexts = if (c in contexts) contexts - c else contexts + c)

/** Every filter off; the typed text is screen A's and stays. */
internal fun SearchFilter.clearedKeepingText(): SearchFilter = SearchFilter(text = text)

/**
 * A typed amount: a comma decimal works; anything that isn't a finite number of zero or more is null.
 * A comma that may group thousands ("1,000", "12,500", or with a point as well) is refused rather
 * than read as a decimal point, which would search for 1. "0,125" is a decimal: no one groups after 0.
 */
internal fun parseAmount(s: String): Double? {
    val t = s.trim()
    if (',' in t && ('.' in t || THOUSANDS.containsMatchIn(t))) return null
    return t.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
}

private val THOUSANDS = Regex("^[1-9]\\d{0,2}(,\\d{3})+$")

/** A tracker condition as a chip: "😴 Sleep at least 6", "No ☕ Coffee". A tracker gone since reads "A tracker". */
@Composable
internal fun trackerChipLabel(c: TrackerCondition, tracker: TrackerEntity?): String {
    val name = tracker?.let { "${it.emoji} ${it.label}" } ?: stringResource(Res.string.chip_a_tracker)
    return when (val t = c.test) {
        TrackerTest.Had -> name
        TrackerTest.DidNotHave -> stringResource(Res.string.chip_tracker_not, name)
        is TrackerTest.AtLeast -> stringResource(Res.string.chip_tracker_at_least, name, formatTrackerValue(t.n))
        is TrackerTest.Below -> stringResource(Res.string.chip_tracker_under, name, formatTrackerValue(t.n))
    }
}
