package com.lattice.core.data.backup

import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.DetailCategoryEntity
import com.lattice.core.data.db.entities.EntryContactEntity
import com.lattice.core.data.db.entities.EntryContextEntity
import com.lattice.core.data.db.entities.EntryEntity
import com.lattice.core.data.db.entities.EntryMentionEntity
import com.lattice.core.data.db.entities.EntryPhotoEntity
import com.lattice.core.data.db.entities.GiftEntity
import com.lattice.core.data.db.entities.PersonDateEntity
import com.lattice.core.data.db.entities.PersonDetailEntity
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.PersonHandleEntity
import com.lattice.core.data.db.entities.PersonLabelEntity
import com.lattice.core.data.db.entities.PersonLinkEntity
import com.lattice.core.data.db.entities.PersonPhotoEntity
import com.lattice.core.data.db.entities.RelationshipLabelEntity
import com.lattice.core.data.db.entities.StayInTouchEntity
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.db.entities.TrackerEventEntity
import kotlin.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The value of [BackupDocument.app] in every Lattice export. */
const val BACKUP_APP = "lattice"

/**
 * The [BackupDocument.formatVersion] this build writes. It also reads 1, which had no
 * [BackupDocument.personPhotos] (a version 1 file is read as having none).
 */
const val BACKUP_FORMAT_VERSION = 2

/**
 * The whole database as one JSON document: `backup.json` inside the export zip, next to the
 * `photos/` images.
 *
 * **Encoding rule: every value is written exactly as the database stores it.**
 * - Instants (`occurredAt`, `createdAt`, `updatedAt` and [exportedAt]) are epoch milliseconds
 *   (a JSON number), like the `INTEGER` columns.
 * - `localDate` is the stored ISO `yyyy-MM-dd` string. It is never recomputed, so an imported
 *   entry keeps the day it was written on, whatever the device zone is now.
 * - Enums are the lowercase database strings (`checkin`, `in_person`, ...).
 * - Booleans are JSON booleans; nulls are written as `null`, never dropped.
 * - IDs are preserved, so every cross-table reference stays valid.
 *
 * Field names are the Kotlin property names (camelCase). There is one row list per table, and
 * every field of every row is required on read: a missing field, an unknown field or an unknown
 * enum value rejects the file ([BackupCodec]). The file is **not encrypted**.
 */
@Serializable
data class BackupDocument(
    @Required val app: String = BACKUP_APP,
    @Required val formatVersion: Int = BACKUP_FORMAT_VERSION,
    @Serializable(with = InstantEpochMillisSerializer::class) val exportedAt: Instant,
    val entries: List<EntryRow>,
    val trackers: List<TrackerRow>,
    val trackerEvents: List<TrackerEventRow>,
    val people: List<PersonRow>,
    val personHandles: List<PersonHandleRow>,
    val contacts: List<ContactRow>,
    val mentions: List<MentionRow>,
    val contexts: List<ContextRow>,
    // People memory. Snoozes are not exported: they refer to ids and expire anyway.
    val detailCategories: List<DetailCategoryRow>,
    val details: List<PersonDetailRow>,
    val dates: List<PersonDateRow>,
    val gifts: List<GiftRow>,
    val relationshipLabels: List<RelationshipLabelRow>,
    val personLabels: List<PersonLabelRow>,
    val personLinks: List<PersonLinkRow>,
    val stayInTouch: List<StayInTouchRow>,
    // Photo rows only. The image files travel in the export archive, not in this JSON.
    val photos: List<PhotoRow>,
    // Format 2. Person photo rows only; their images travel in the archive beside the entries'.
    val personPhotos: List<PersonPhotoRow>,
)

/** `entries`. Times are epoch ms; [localDate] is ISO `yyyy-MM-dd`. */
@Serializable
data class EntryRow(
    val id: Long,
    val kind: EntryKind,
    val occurredAt: Long,
    val localDate: String,
    val valence: Double?,
    val energy: Double?,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** `trackers`. */
@Serializable
data class TrackerRow(
    val id: Long,
    val tag: String,
    val label: String,
    val emoji: String,
    val kind: TrackerKind,
    val unit: String?,
    val onBoard: Boolean,
    val boardOrder: Int,
    val archived: Boolean,
)

/** `tracker_events`. */
@Serializable
data class TrackerEventRow(
    val id: Long,
    val entryId: Long,
    val trackerId: Long,
    val value: Double?,
    val source: EventSource,
)

/** `people`. [createdAt] is epoch ms. */
@Serializable
data class PersonRow(
    val id: Long,
    val displayName: String,
    val createdAt: Long,
    val archived: Boolean,
)

/** `person_handles`: the handle is the key. */
@Serializable
data class PersonHandleRow(
    val handle: String,
    val personId: Long,
    val isPrimary: Boolean,
)

/** `entry_contacts`. */
@Serializable
data class ContactRow(
    val entryId: Long,
    val personId: Long,
    val mode: ContactMode?,
)

/** `entry_mentions`. */
@Serializable
data class MentionRow(
    val entryId: Long,
    val personId: Long,
)

/** `entry_contexts`. */
@Serializable
data class ContextRow(
    val entryId: Long,
    val kind: ContextKind,
    val value: String,
)

/** `detail_categories`. */
@Serializable
data class DetailCategoryRow(
    val id: Long,
    val name: String,
    val builtinKey: String?,
    val sortOrder: Int,
    val hidden: Boolean,
)

/** `person_details`. Times are epoch ms. */
@Serializable
data class PersonDetailRow(
    val id: Long,
    val personId: Long,
    val categoryId: Long,
    val text: String,
    val sourceEntryId: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)

/** `person_dates`. */
@Serializable
data class PersonDateRow(
    val id: Long,
    val personId: Long,
    val label: String,
    val month: Int,
    val day: Int,
    val year: Int?,
    val repeatsYearly: Boolean,
    val headsUpDays: Int?,
    val createdAt: Long,
)

/** `gifts`. [boughtOn] and [givenOn] are ISO `yyyy-MM-dd`. */
@Serializable
data class GiftRow(
    val id: Long,
    val personId: Long,
    val text: String,
    val occasion: String?,
    val status: GiftStatus,
    val boughtOn: String?,
    val givenOn: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/** `relationship_labels`. */
@Serializable
data class RelationshipLabelRow(
    val id: Long,
    val name: String,
    val builtinKey: String?,
    val sortOrder: Int,
)

/** `person_labels`. */
@Serializable
data class PersonLabelRow(
    val personId: Long,
    val labelId: Long,
)

/** `person_links`. */
@Serializable
data class PersonLinkRow(
    val id: Long,
    val personA: Long,
    val personB: Long,
    val labelAToB: String,
    val labelBToA: String,
)

/** `stay_in_touch`. [enabledAt] is epoch ms. */
@Serializable
data class StayInTouchRow(
    val personId: Long,
    val everyWeeks: Int,
    val enabledAt: Long,
)

/** `entry_photos`. [fileName] is a lowercase UUID (the app-private file); [addedAt] is epoch ms. */
@Serializable
data class PhotoRow(
    val id: Long,
    val entryId: Long,
    val fileName: String,
    val position: Int,
    val width: Int,
    val height: Int,
    val addedAt: Long,
)

/**
 * `person_photos`: one per person. [fileName] is a lowercase UUID, never shared with an entry
 * photo; its image is `photos/<fileName>.jpg` in the archive.
 */
@Serializable
data class PersonPhotoRow(
    val personId: Long,
    val fileName: String,
    val width: Int,
    val height: Int,
)

/** [Instant] as epoch milliseconds, the way the database stores time. */
internal object InstantEpochMillisSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.lattice.EpochMillisInstant", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeLong(value.toEpochMilliseconds())

    override fun deserialize(decoder: Decoder): Instant = Instant.fromEpochMilliseconds(decoder.decodeLong())
}

// --- Entity <-> row mapping (one-to-one, field for field) ---

internal fun EntryEntity.toRow() = EntryRow(id, kind, occurredAt, localDate, valence, energy, text, createdAt, updatedAt)
internal fun EntryRow.toEntity() = EntryEntity(id, kind, occurredAt, localDate, valence, energy, text, createdAt, updatedAt)

internal fun TrackerEntity.toRow() = TrackerRow(id, tag, label, emoji, kind, unit, onBoard, boardOrder, archived)
internal fun TrackerRow.toEntity() = TrackerEntity(id, tag, label, emoji, kind, unit, onBoard, boardOrder, archived)

internal fun TrackerEventEntity.toRow() = TrackerEventRow(id, entryId, trackerId, value, source)
internal fun TrackerEventRow.toEntity() = TrackerEventEntity(id, entryId, trackerId, value, source)

internal fun PersonEntity.toRow() = PersonRow(id, displayName, createdAt, archived)
internal fun PersonRow.toEntity() = PersonEntity(id, displayName, createdAt, archived)

internal fun PersonHandleEntity.toRow() = PersonHandleRow(handle, personId, isPrimary)
internal fun PersonHandleRow.toEntity() = PersonHandleEntity(handle, personId, isPrimary)

internal fun EntryContactEntity.toRow() = ContactRow(entryId, personId, mode)
internal fun ContactRow.toEntity() = EntryContactEntity(entryId, personId, mode)

internal fun EntryMentionEntity.toRow() = MentionRow(entryId, personId)
internal fun MentionRow.toEntity() = EntryMentionEntity(entryId, personId)

internal fun EntryContextEntity.toRow() = ContextRow(entryId, kind, value)
internal fun ContextRow.toEntity() = EntryContextEntity(entryId, kind, value)

internal fun DetailCategoryEntity.toRow() = DetailCategoryRow(id, name, builtinKey, sortOrder, hidden)
internal fun DetailCategoryRow.toEntity() = DetailCategoryEntity(id, name, builtinKey, sortOrder, hidden)

internal fun PersonDetailEntity.toRow() = PersonDetailRow(id, personId, categoryId, text, sourceEntryId, createdAt, updatedAt)
internal fun PersonDetailRow.toEntity() = PersonDetailEntity(id, personId, categoryId, text, sourceEntryId, createdAt, updatedAt)

internal fun PersonDateEntity.toRow() = PersonDateRow(id, personId, label, month, day, year, repeatsYearly, headsUpDays, createdAt)
internal fun PersonDateRow.toEntity() = PersonDateEntity(id, personId, label, month, day, year, repeatsYearly, headsUpDays, createdAt)

internal fun GiftEntity.toRow() = GiftRow(id, personId, text, occasion, status, boughtOn, givenOn, createdAt, updatedAt)
internal fun GiftRow.toEntity() = GiftEntity(id, personId, text, occasion, status, boughtOn, givenOn, createdAt, updatedAt)

internal fun RelationshipLabelEntity.toRow() = RelationshipLabelRow(id, name, builtinKey, sortOrder)
internal fun RelationshipLabelRow.toEntity() = RelationshipLabelEntity(id, name, builtinKey, sortOrder)

internal fun PersonLabelEntity.toRow() = PersonLabelRow(personId, labelId)
internal fun PersonLabelRow.toEntity() = PersonLabelEntity(personId, labelId)

internal fun PersonLinkEntity.toRow() = PersonLinkRow(id, personA, personB, labelAToB, labelBToA)
internal fun PersonLinkRow.toEntity() = PersonLinkEntity(id, personA, personB, labelAToB, labelBToA)

internal fun StayInTouchEntity.toRow() = StayInTouchRow(personId, everyWeeks, enabledAt)
internal fun StayInTouchRow.toEntity() = StayInTouchEntity(personId, everyWeeks, enabledAt)

internal fun EntryPhotoEntity.toRow() = PhotoRow(id, entryId, fileName, position, width, height, addedAt)
internal fun PhotoRow.toEntity() = EntryPhotoEntity(id, entryId, fileName, position, width, height, addedAt)

internal fun PersonPhotoEntity.toRow() = PersonPhotoRow(personId, fileName, width, height)
internal fun PersonPhotoRow.toEntity() = PersonPhotoEntity(personId, fileName, width, height)
