package com.lattice.core.ui.components

import androidx.compose.runtime.Composable
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.tracker_added
import com.lattice.core.ui.resources.tracker_added_that_day
import com.lattice.core.ui.resources.tracker_count_that_day
import com.lattice.core.ui.resources.tracker_count_today
import com.lattice.core.ui.resources.tracker_value_that_day
import com.lattice.core.ui.resources.tracker_value_today
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * How many board trackers the check-in shows before "N more" (#169). The tracker board reads it
 * too, to say where "N more" starts.
 */
const val TRACKERS_SHOWN = 7

/** A tracker value as the app shows it: "7" for a whole number, "7.5" otherwise. */
fun formatTrackerValue(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()

/** A [TrackerTile]'s label: a value tracker holding a value shows it ("7.5 h") instead of its name. */
fun trackerTileLabel(label: String, kind: TrackerKind, unit: String?, value: Double?): String = when {
    kind == TrackerKind.VALUE && value != null -> listOfNotNull(formatTrackerValue(value), unit).joinToString(" ")
    else -> label
}

/**
 * A [TrackerTile]'s detail for this check-in's tap: "Added today" for a toggle, "2 today" for a
 * count, "Today" for a value (its value is the label); null when nothing is tapped. A check-in on
 * another day ([today] false) says "that day" instead (#186).
 */
@Composable
fun trackerTileDetail(kind: TrackerKind, active: Boolean, count: Int, value: Double?, today: Boolean = true): String? = when (kind) {
    TrackerKind.TOGGLE -> if (active) stringResource(if (today) Res.string.tracker_added else Res.string.tracker_added_that_day) else null

    TrackerKind.COUNT -> if (count > 0) {
        pluralStringResource(if (today) Res.plurals.tracker_count_today else Res.plurals.tracker_count_that_day, count, count)
    } else {
        null
    }

    TrackerKind.VALUE -> if (value != null) stringResource(if (today) Res.string.tracker_value_today else Res.string.tracker_value_that_day) else null
}
