package com.lattice.core.data.backup

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.reminders.DateMath
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** A file [BackupCodec.decode] refuses. [reason] is a sentence fit to show the user. */
class BackupFormatException(val reason: String, cause: Throwable? = null) : Exception(reason, cause)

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
     * Parses an export. Throws [BackupFormatException], and nothing else, when the bytes are not
     * UTF-8 JSON, `app` is not `"lattice"`, `formatVersion` is newer than [BACKUP_FORMAT_VERSION]
     * (or not a positive integer), a field is missing, unknown or of the wrong type, or a row is
     * invalid (non-positive or duplicate id, a reference to a row that is not in the file, a bad
     * date, a mood outside `[-1, 1]`, a check-in without a valence).
     */
    fun decode(bytes: ByteArray): BackupDocument = decode(bytes, standalone = false)

    /**
     * [decode] for a JSON file imported on its own (not from an export zip). A format 3 file is
     * refused: its photos travel only in the zip, so importing the JSON alone would lose them.
     */
    fun decodeStandalone(bytes: ByteArray): BackupDocument = decode(bytes, standalone = true)

    private fun decode(bytes: ByteArray, standalone: Boolean): BackupDocument {
        val text = try {
            bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        } catch (e: CharacterCodingException) {
            throw BackupFormatException("This file isn't text, so it can't be a Lattice export.", e)
        }
        val root: JsonElement = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            throw BackupFormatException("This file isn't valid JSON, so it can't be a Lattice export.", e)
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException("This file isn't valid JSON, so it can't be a Lattice export.", e)
        }
        val obj = root as? JsonObject ?: throw BackupFormatException(NOT_LATTICE)
        val app = (obj["app"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (app != BACKUP_APP) throw BackupFormatException(NOT_LATTICE)
        val version = (obj["formatVersion"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            ?: throw BackupFormatException("This Lattice export has no valid format version.")
        if (version > BACKUP_FORMAT_VERSION) {
            throw BackupFormatException(
                "This export was made by a newer version of Lattice (format $version). Update Lattice to import it.",
            )
        }
        if (version < 1) throw BackupFormatException("This Lattice export has no valid format version.")
        if (standalone && version >= 3) throw BackupFormatException(STANDALONE_V3)

        val source = when (version) {
            1 -> upgradeV2(upgradeV1(obj))
            2 -> upgradeV2(obj)
            else -> obj
        }
        val doc = try {
            json.decodeFromJsonElement(BackupDocument.serializer(), source)
        } catch (e: SerializationException) {
            throw BackupFormatException("This Lattice export is incomplete or damaged: ${e.message?.lineSequence()?.first()}", e)
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException("This Lattice export is incomplete or damaged: ${e.message?.lineSequence()?.first()}", e)
        }
        validate(doc)
        return doc
    }

    private val V2_KEYS = listOf(
        "detailCategories", "details", "dates", "gifts",
        "relationshipLabels", "personLabels", "personLinks", "stayInTouch",
    )

    /** A format 1 file predates the people-memory tables: it must not carry them, and gets them empty. */
    private fun upgradeV1(obj: JsonObject): JsonObject {
        if (V2_KEYS.any { it in obj }) damaged("a format 1 file contains people-memory tables")
        return JsonObject(
            obj + V2_KEYS.associateWith { JsonArray(emptyList()) } +
                ("formatVersion" to JsonPrimitive(BACKUP_FORMAT_VERSION)),
        )
    }

    /** A format 2 file predates photos: it must not carry them, and gets them empty. */
    private fun upgradeV2(obj: JsonObject): JsonObject {
        if ("photos" in obj) damaged("a format ${(obj["formatVersion"] as? JsonPrimitive)?.content ?: 2} file contains photos")
        return JsonObject(
            obj + ("photos" to JsonArray(emptyList())) + ("formatVersion" to JsonPrimitive(BACKUP_FORMAT_VERSION)),
        )
    }

    private val PHOTO_FILE_NAME = Regex("^[0-9a-f-]{36}$")

    private const val NOT_LATTICE = "This file isn't a Lattice export."
    private const val STANDALONE_V3 =
        "This is the backup.json from inside a Lattice export. Import the whole .zip file instead, so its photos come too."

    private fun damaged(detail: String): Nothing =
        throw BackupFormatException("This Lattice export is incomplete or damaged: $detail.")

    /** The ids of one list, refused unless every id is positive and none repeats. */
    private fun uniquePositive(name: String, ids: List<Long>): Set<Long> {
        if (ids.any { it <= 0 }) damaged("$name has an id that is not positive")
        val set = ids.toSet()
        if (set.size != ids.size) damaged("$name has a repeated id")
        return set
    }

    private fun validate(doc: BackupDocument) {
        val entryIds = uniquePositive("entries", doc.entries.map { it.id })
        val trackerIds = uniquePositive("trackers", doc.trackers.map { it.id })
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
                damaged("date ${r.id} is invalid: $it")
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
