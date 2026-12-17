package com.lattice.core.data.daylio

import com.lattice.core.data.mood.Face
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/**
 * The parts of a Daylio backup's JSON the import reads, with Daylio's field names. Everything else
 * (goals, milestones, reminders, prefs…) is ignored when decoding.
 */
@Serializable
data class DaylioDocument(
    val dayEntries: List<DaylioEntry>,
    val customMoods: List<DaylioMood>,
    val tags: List<DaylioTag>,
    @SerialName("tag_groups") val tagGroups: List<DaylioTagGroup>,
    val assets: List<DaylioAssetRow> = emptyList(),
)

/** One Daylio entry. [month] is 0-based; [datetime] is epoch ms and [timeZoneOffset] ms. */
@Serializable
data class DaylioEntry(
    val id: Long,
    val datetime: Long,
    val timeZoneOffset: Long,
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int,
    val minute: Int,
    val mood: Long,
    val tags: List<Long> = emptyList(),
    val note: String? = null,
    @SerialName("note_title") val noteTitle: String? = null,
    val assets: List<Long> = emptyList(),
)

@Serializable
data class DaylioMood(
    val id: Long,
    @SerialName("mood_group_id") val moodGroupId: Int,
)

@Serializable
data class DaylioTag(
    val id: Long,
    val name: String,
    @SerialName("id_tag_group") val groupId: Long,
    val order: Int,
    val state: Int,
)

@Serializable
data class DaylioTagGroup(
    val id: Long,
    val name: String,
    val order: Int,
)

@Serializable
data class DaylioAssetRow(
    val id: Long,
    val checksum: String,
    val type: Int,
)

/** The date the entry had where it was written: `datetime + timeZoneOffset`, read as UTC. */
val DaylioEntry.localDate: LocalDate
    get() = Instant.fromEpochMilliseconds(datetime + timeZoneOffset).toLocalDateTime(TimeZone.UTC).date

/** Daylio's state 0 is an active activity; anything else is archived. */
val DaylioTag.archived: Boolean get() = state != 0

/** Daylio's five mood groups, best first. */
fun DaylioMood.face(): Face = when (moodGroupId) {
    1 -> Face.GREAT
    2 -> Face.GOOD
    3 -> Face.MEH
    4 -> Face.BAD
    5 -> Face.AWFUL
    else -> throw DaylioFormatException(DaylioProblem.DAMAGED)
}
