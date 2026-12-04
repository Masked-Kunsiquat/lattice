package com.lattice.core.data.backup

import com.lattice.core.data.db.EntryKind
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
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
    fun decode(bytes: ByteArray): BackupDocument {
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

        val doc = try {
            json.decodeFromJsonElement(BackupDocument.serializer(), obj)
        } catch (e: SerializationException) {
            throw BackupFormatException("This Lattice export is incomplete or damaged: ${e.message?.lineSequence()?.first()}", e)
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException("This Lattice export is incomplete or damaged: ${e.message?.lineSequence()?.first()}", e)
        }
        validate(doc)
        return doc
    }

    private const val NOT_LATTICE = "This file isn't a Lattice export."

    private fun damaged(detail: String): Nothing =
        throw BackupFormatException("This Lattice export is incomplete or damaged: $detail.")

    private fun validate(doc: BackupDocument) {
        fun uniquePositive(name: String, ids: List<Long>): Set<Long> {
            if (ids.any { it <= 0 }) damaged("$name has an id that is not positive")
            val set = ids.toSet()
            if (set.size != ids.size) damaged("$name has a repeated id")
            return set
        }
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
    }
}
