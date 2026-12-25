package com.lattice.features.insights

import androidx.compose.runtime.Composable
import com.lattice.core.data.insights.InsightRow
import com.lattice.core.data.insights.RowSubject
import com.lattice.core.data.search.DateRange
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.TrackerCondition
import com.lattice.core.data.search.TrackerTest
import com.lattice.core.ui.text.plainTenths
import com.lattice.features.insights.resources.Res
import com.lattice.features.insights.resources.insights_value_label
import com.lattice.features.insights.resources.insights_weekdays
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/** The width of the range bar on each side of zero, in faces or steps. */
private const val RANGE_HALF_WIDTH = 1.5

/** Where [x] falls on the range bar, 0 at −1.5, 0.5 at zero, 1 at +1.5 (clamped). */
internal fun rangeFraction(x: Double): Float = ((x / RANGE_HALF_WIDTH + 1) / 2).coerceIn(0.0, 1.0).toFloat()

/**
 * The search that reads a tracker row's "with" side over [from]..[to] (#58): had it, or at least its
 * threshold for a VALUE row (search sums real values only, as the row does). Approximate by design
 * (search lists entries, not days). Weekdays: none.
 */
internal fun InsightRow.searchFilter(from: LocalDate, to: LocalDate): SearchFilter? {
    val tracker = subject as? RowSubject.Tracker ?: return null
    val test = tracker.atLeast?.let { TrackerTest.AtLeast(it) } ?: TrackerTest.Had
    return SearchFilter(trackers = listOf(TrackerCondition(tracker.tracker.id, test)), dates = DateRange(from, to))
}

/** A row's label: "🏃 exercise", "7 h or more 😴 sleep", or the weekday's name. */
@Composable
internal fun RowSubject.label(): String = when (this) {
    is RowSubject.Tracker -> {
        val name = "${tracker.emoji} ${tracker.label}"
        val threshold = atLeast
        if (threshold == null) {
            name
        } else {
            val amount = plainTenths(threshold) + tracker.unit?.let { " $it" }.orEmpty()
            stringResource(Res.string.insights_value_label, amount, name)
        }
    }

    is RowSubject.Weekday -> stringArrayResource(Res.array.insights_weekdays)[day.ordinal]
}
