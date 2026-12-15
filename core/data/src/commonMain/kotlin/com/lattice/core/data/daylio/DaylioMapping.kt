package com.lattice.core.data.daylio

import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity

/** What one Daylio activity becomes. */
sealed interface ActivityChoice {
    /** A tap on an existing tracker: null for a toggle, 1 for a count. */
    data class ExistingTracker(val trackerId: Long) : ActivityChoice

    /** A tap on a tracker the import creates (toggle, off the board). */
    data object NewTracker : ActivityChoice

    /** A value on the Sleep tracker. */
    data class SleepHours(val hours: Double) : ActivityChoice

    /** A `~place` token in the note. */
    data object Place : ActivityChoice

    /** A `+context` token in the note. */
    data object Context : ActivityChoice

    data object Skip : ActivityChoice
}

/**
 * One used Daylio activity on the mapping screen. [clashLabel] is the label of an existing tracker
 * with the same name (any kind: a row that defaulted to a toggle can be switched to "New tracker"),
 * shown so the owner sees why the new tracker's label differs.
 */
data class ActivityRow(
    val tagId: Long,
    val name: String,
    val groupId: Long,
    val uses: Int,
    val archived: Boolean,
    val choice: ActivityChoice,
    val clashLabel: String?,
)

/** The label a new tracker made from this row gets. */
fun ActivityRow.newTrackerLabel(): String = if (clashLabel != null) "$name (Daylio)" else name

/** The unarchived VALUE tracker tagged `sleep`, the only target for sleep hours. */
fun sleepTracker(trackers: List<TrackerEntity>): TrackerEntity? =
    trackers.firstOrNull { it.tag == "sleep" && it.kind == TrackerKind.VALUE && !it.archived }

/**
 * The mapping screen's rows with their defaults, in Daylio's group order then activity order;
 * activities no entry uses are left out. Defaults: an hour range → sleep hours (only when
 * [sleepTracker] exists); a name matching a TOGGLE tracker's label or tag → that tracker;
 * anything else → a new tracker. Every row records a same-name tracker as its [ActivityRow.clashLabel].
 */
fun defaultRows(doc: DaylioDocument, trackers: List<TrackerEntity>): List<ActivityRow> {
    val uses = doc.dayEntries.flatMap { it.tags.distinct() }.groupingBy { it }.eachCount()
    val groupOrder = doc.tagGroups.associate { it.id to it.order }
    val sleep = sleepTracker(trackers)
    fun named(t: TrackerEntity, name: String) =
        t.label.equals(name.trim(), ignoreCase = true) || t.tag == tokenName(name)
    return doc.tags
        .filter { (uses[it.id] ?: 0) > 0 }
        .sortedWith(compareBy({ groupOrder[it.groupId] ?: Int.MAX_VALUE }, { it.order }))
        .map { tag ->
            val hours = sleepHours(tag.name)
            val toggle = trackers.firstOrNull { it.kind == TrackerKind.TOGGLE && named(it, tag.name) }
            // Any same-name tracker, the matched toggle included: a new tracker made instead gets "(Daylio)".
            val clash = trackers.firstOrNull { it.kind != TrackerKind.TOGGLE && named(it, tag.name) } ?: toggle
            val choice = when {
                hours != null && sleep != null -> ActivityChoice.SleepHours(hours)
                toggle != null -> ActivityChoice.ExistingTracker(toggle.id)
                else -> ActivityChoice.NewTracker
            }
            ActivityRow(
                tagId = tag.id,
                name = tag.name,
                groupId = tag.groupId,
                uses = uses.getValue(tag.id),
                archived = tag.archived,
                choice = choice,
                clashLabel = clash?.label,
            )
        }
}

/** A unique tag for each row that makes a new tracker, avoiding [existingTags] and each other (`_2`, `_3`…). */
fun newTrackerTags(rows: List<ActivityRow>, existingTags: Set<String>): Map<Long, String> {
    val taken = existingTags.mapTo(HashSet()) { it.lowercase() }
    val out = LinkedHashMap<Long, String>()
    for (row in rows) {
        if (row.choice != ActivityChoice.NewTracker) continue
        val base = tokenName(row.name)
        var tag = base
        var n = 2
        while (tag in taken) tag = "${base}_${n++}"
        taken += tag
        out[row.tagId] = tag
    }
    return out
}
