package com.lattice.core.data.backup

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.reminders.DateMath
import com.lattice.core.data.repository.isTokenName
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Why an import (or, for [SWAP_PENDING], an export or commit) refuses (#110): a code, never copy.
 * The settings screen words each one.
 */
enum class BackupProblem {
    // BackupCodec.decode
    NOT_TEXT,
    NOT_JSON,
    NOT_LATTICE,
    NO_VERSION,
    NEWER_VERSION,
    DAMAGED,

    // ZipBackupTransfer
    NOT_A_ZIP,
    TOO_BIG,
    DAMAGED_ZIP,
    NO_JSON,
    UNEXPECTED_ENTRY,
    MISSING_IMAGE,
    IMAGE_TOO_LARGE,
    BAD_IMAGE,
    KEY_FAILED,

    /** Photos from an earlier import are still being put in place. */
    SWAP_PENDING,

    /** An encrypted backup (#195): it needs its password or recovery code. */
    LOCKED,

    /** Neither the password nor the recovery code of this encrypted backup. */
    WRONG_SECRET,

    /** The phone could not give the memory that checking a password takes. */
    NOT_ENOUGH_MEMORY,
}

/**
 * A file the import refuses, and why. [detail] is the technical reason a [BackupProblem.DAMAGED]
 * file was refused (a parser's first line, or which row is wrong), shown after the sentence as it
 * is. [version] is set for [BackupProblem.NEWER_VERSION].
 */
class BackupFormatException(
    val problem: BackupProblem,
    val detail: String? = null,
    val version: Int? = null,
    cause: Throwable? = null,
) : Exception(problem.name + (detail?.let { ": $it" } ?: ""), cause)

/**
 * The largest id a backup may hold (2^53). Lattice's own ids are nowhere near it; an id near
 * Long.MAX_VALUE would push SQLite's AUTOINCREMENT counter to its end, and every later insert into
 * that table would fail (code scanning alert #2).
 */
const val MAX_BACKUP_ID: Long = 1L shl 53

/**
 * Reads and writes [BackupDocument] as UTF-8 JSON. [decode] is the gate in front of an import: a
 * file it returns is structurally sound; the database is still the final check (foreign keys,
 * unique tags) inside `BackupRepository.replaceAll`'s one transaction.
 */
object BackupCodec {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
        isLenient = false
        allowSpecialFloatingPointValues = false
    }

    fun encode(doc: BackupDocument): ByteArray =
        json.encodeToString(BackupDocument.serializer(), doc).encodeToByteArray()

    /**
     * Parses an export's `backup.json`. Throws [BackupFormatException], and nothing else, when the
     * bytes are not UTF-8 JSON, `app` is not `"lattice"`, `formatVersion` is not
     * [BACKUP_FORMAT_VERSION] or 1 (a higher one asks for an update; 1 is read as having no
     * people's photos), a field is missing, unknown or of
     * the wrong type, or a row is invalid (non-positive or duplicate id, a reference to a row that
     * is not in the file, a bad date, a mood outside `[-1, 1]`, a check-in without a valence).
     */
    fun decode(bytes: ByteArray): BackupDocument {
        val text = try {
            bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        } catch (e: CharacterCodingException) {
            throw BackupFormatException(BackupProblem.NOT_TEXT, cause = e)
        }
        val root: JsonElement = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            throw BackupFormatException(BackupProblem.NOT_JSON, cause = e)
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException(BackupProblem.NOT_JSON, cause = e)
        }
        val obj = root as? JsonObject ?: throw BackupFormatException(BackupProblem.NOT_LATTICE)
        val app = (obj["app"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (app != BACKUP_APP) throw BackupFormatException(BackupProblem.NOT_LATTICE)
        val version = (obj["formatVersion"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            ?: throw BackupFormatException(BackupProblem.NO_VERSION)
        if (version > BACKUP_FORMAT_VERSION) {
            throw BackupFormatException(BackupProblem.NEWER_VERSION, version = version)
        }
        if (version != BACKUP_FORMAT_VERSION && version != 1) throw BackupFormatException(BackupProblem.NO_VERSION)
        val current = if (version == 1) upgradedFromOne(obj) else obj
        val doc = try {
            json.decodeFromJsonElement(BackupDocument.serializer(), current)
        } catch (e: SerializationException) {
            throw BackupFormatException(BackupProblem.DAMAGED, e.message?.lineSequence()?.first(), cause = e)
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException(BackupProblem.DAMAGED, e.message?.lineSequence()?.first(), cause = e)
        }
        val normalised = doc.withTokenNamesNormalised()
        validate(normalised)
        return normalised
    }

    /**
     * A format 1 file read as format 2: no people's photos, and the version to match, so every
     * other check runs on it as it always did. A file that has the field was never in format 1.
     */
    private fun upgradedFromOne(obj: JsonObject): JsonObject {
        if ("personPhotos" in obj) throw BackupFormatException(BackupProblem.DAMAGED, "a version 1 file has people's photos")
        return JsonObject(obj + mapOf("formatVersion" to JsonPrimitive(BACKUP_FORMAT_VERSION), "personPhotos" to JsonArray(emptyList())))
    }

    /**
     * Tracker tags and handles trimmed and lowercased, as the repositories store them: the token
     * parser lowercases what it reads, so a hand-edited `Walk` would otherwise match no text.
     */
    private fun BackupDocument.withTokenNamesNormalised(): BackupDocument = copy(
        trackers = trackers.map { it.copy(tag = it.tag.trim().lowercase()) },
        personHandles = personHandles.map { it.copy(handle = it.handle.trim().lowercase()) },
    )

    /**
     * A name the token parser can have written: letters, digits or `_`, lowercased. Lowercasing adds
     * one character that is none of those: "İ" becomes "i" + U+0307 (a combining dot), and
     * text-made tracker tags keep it, so Lattice must accept that pair to restore its own export.
     * Any other combining mark ends a token when the parser reads it, so it is refused.
     */
    private fun isParsedName(name: String): Boolean = isTokenName(name.replace("i\u0307", "i"))

    private val PHOTO_FILE_NAME = Regex("^[0-9a-f-]{36}$")

    private fun damaged(detail: String): Nothing = throw BackupFormatException(BackupProblem.DAMAGED, detail)

    /** The ids of one list, refused unless every id is positive, at most [MAX_BACKUP_ID], and none repeats. */
    private fun uniquePositive(name: String, ids: List<Long>): Set<Long> {
        if (ids.any { it <= 0 }) damaged("$name has an id that is not positive")
        if (ids.any { it > MAX_BACKUP_ID }) damaged("$name has an id that is too large")
        val set = ids.toSet()
        if (set.size != ids.size) damaged("$name has a repeated id")
        return set
    }

    private fun validate(doc: BackupDocument) {
        val entryIds = uniquePositive("entries", doc.entries.map { it.id })
        val trackerIds = uniquePositive("trackers", doc.trackers.map { it.id })
        // Checked here, not left to the unique index: a repeat would otherwise fail only after the
        // "Replace everything?" confirm, with a raw database error.
        for (t in doc.trackers) if (!isParsedName(t.tag)) damaged("tracker ${t.id} has a tag no text can match")
        doc.trackers.groupBy { it.tag }.values.firstOrNull { it.size > 1 }?.let { damaged("the tracker tag ${it.first().tag} is repeated") }
        uniquePositive("trackerEvents", doc.trackerEvents.map { it.id })
        val personIds = uniquePositive("people", doc.people.map { it.id })

        for (e in doc.entries) {
            try {
                LocalDate.parse(e.localDate)
            } catch (x: IllegalArgumentException) {
                damaged("entry ${e.id} has an invalid date")
            }
            if (e.valence != null && e.valence !in -1.0..1.0) damaged("entry ${e.id} has a valence outside -1..1")
            if (e.energy != null && e.energy !in -1.0..1.0) damaged("entry ${e.id} has an energy outside -1..1")
            if (e.kind == EntryKind.CHECKIN && e.valence == null) damaged("check-in ${e.id} has no valence")
        }
        fun ref(ok: Boolean, what: String) {
            if (!ok) damaged(what)
        }
        for (r in doc.trackerEvents) {
            ref(r.entryId in entryIds && r.trackerId in trackerIds, "tracker event ${r.id} points at a missing row")
        }
        for (r in doc.personHandles) if (!isParsedName(r.handle)) damaged("a handle of person ${r.personId} is not one text can match")
        if (doc.personHandles.map { it.handle }.toSet().size != doc.personHandles.size) damaged("a handle is repeated")
        for (r in doc.personHandles) ref(r.personId in personIds, "handle ${r.handle} points at a missing person")
        if (doc.contacts.map { it.entryId to it.personId }.toSet().size != doc.contacts.size) damaged("a contact is repeated")
        for (r in doc.contacts) ref(r.entryId in entryIds && r.personId in personIds, "a contact points at a missing row")
        if (doc.mentions.toSet().size != doc.mentions.size) damaged("a mention is repeated")
        for (r in doc.mentions) ref(r.entryId in entryIds && r.personId in personIds, "a mention points at a missing row")
        if (doc.contexts.toSet().size != doc.contexts.size) damaged("a context is repeated")
        for (r in doc.contexts) ref(r.entryId in entryIds, "a context points at a missing entry")

        validatePeopleMemory(doc, entryIds, personIds)
        validatePhotos(doc, entryIds)
        validatePersonPhotos(doc, personIds)
    }

    private fun validatePhotos(doc: BackupDocument, entryIds: Set<Long>) {
        uniquePositive("photos", doc.photos.map { it.id })
        if (doc.photos.map { it.fileName }.toSet().size != doc.photos.size) damaged("a photo file name is repeated")
        for (r in doc.photos) {
            if (r.entryId !in entryIds) damaged("photo ${r.id} points at a missing entry")
            if (!PHOTO_FILE_NAME.matches(r.fileName)) damaged("photo ${r.id} has an invalid file name")
            if (r.position < 0) damaged("photo ${r.id} has a negative position")
            if (r.width <= 0 || r.height <= 0) damaged("photo ${r.id} has an invalid size")
        }
    }

    private fun validatePersonPhotos(doc: BackupDocument, personIds: Set<Long>) {
        if (doc.personPhotos.map { it.personId }.toSet().size != doc.personPhotos.size) damaged("a person has two photos")
        // One file belongs to one row, across both lists: a shared name could be deleted with the other row.
        val names = doc.photos.map { it.fileName } + doc.personPhotos.map { it.fileName }
        if (names.toSet().size != names.size) damaged("a photo file name is repeated")
        for (r in doc.personPhotos) {
            if (r.personId !in personIds) damaged("a person photo points at a missing person")
            if (!PHOTO_FILE_NAME.matches(r.fileName)) damaged("a person photo has an invalid file name")
            if (r.width <= 0 || r.height <= 0) damaged("a person photo has an invalid size")
        }
    }

    private fun validatePeopleMemory(doc: BackupDocument, entryIds: Set<Long>, personIds: Set<Long>) {
        fun ref(ok: Boolean, what: String) {
            if (!ok) damaged(what)
        }
        fun isoDate(value: String?, what: String) {
            if (value == null) return
            try {
                LocalDate.parse(value)
            } catch (x: IllegalArgumentException) {
                damaged("$what is not a valid date")
            }
        }
        fun uniqueKeys(name: String, keys: List<String?>) {
            val real = keys.filterNotNull()
            if (real.toSet().size != real.size) damaged("$name has a repeated built-in key")
        }
        val categoryIds = uniquePositive("detailCategories", doc.detailCategories.map { it.id })
        uniqueKeys("detailCategories", doc.detailCategories.map { it.builtinKey })
        val labelIds = uniquePositive("relationshipLabels", doc.relationshipLabels.map { it.id })
        uniqueKeys("relationshipLabels", doc.relationshipLabels.map { it.builtinKey })
        uniquePositive("details", doc.details.map { it.id })
        uniquePositive("dates", doc.dates.map { it.id })
        uniquePositive("gifts", doc.gifts.map { it.id })
        uniquePositive("personLinks", doc.personLinks.map { it.id })

        for (r in doc.details) {
            ref(r.personId in personIds, "detail ${r.id} points at a missing person")
            ref(r.categoryId in categoryIds, "detail ${r.id} points at a missing category")
            ref(r.sourceEntryId == null || r.sourceEntryId in entryIds, "detail ${r.id} points at a missing entry")
        }
        for (r in doc.dates) {
            ref(r.personId in personIds, "date ${r.id} points at a missing person")
            DateMath.dateProblem(r.month, r.day, r.year, r.repeatsYearly, r.headsUpDays)?.let {
                damaged("date ${r.id} is invalid: ${it.name}")
            }
        }
        for (r in doc.gifts) {
            ref(r.personId in personIds, "gift ${r.id} points at a missing person")
            isoDate(r.boughtOn, "gift ${r.id} boughtOn")
            isoDate(r.givenOn, "gift ${r.id} givenOn")
        }
        if (doc.personLabels.map { it.personId to it.labelId }.toSet().size != doc.personLabels.size) {
            damaged("a person label is repeated")
        }
        for (r in doc.personLabels) ref(r.personId in personIds && r.labelId in labelIds, "a person label points at a missing row")
        for (r in doc.personLinks) {
            ref(r.personA <= r.personB, "link ${r.id} is not in canonical order (personA must be lower than personB)")
            ref(r.personA != r.personB, "link ${r.id} joins a person to themselves")
            ref(r.personA in personIds && r.personB in personIds, "link ${r.id} points at a missing person")
        }
        if (doc.personLinks.map { it.personA to it.personB }.toSet().size != doc.personLinks.size) damaged("a link is repeated")
        if (doc.stayInTouch.map { it.personId }.toSet().size != doc.stayInTouch.size) damaged("a stay-in-touch row is repeated")
        for (r in doc.stayInTouch) {
            ref(r.personId in personIds, "a stay-in-touch row points at a missing person")
            ref(r.everyWeeks in 1..52, "a stay-in-touch row has an interval outside 1..52 weeks")
        }
    }
}
