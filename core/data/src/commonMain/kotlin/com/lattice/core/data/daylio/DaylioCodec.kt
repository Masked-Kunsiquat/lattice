package com.lattice.core.data.daylio

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

const val DAYLIO_NOT_A_BACKUP = "This file isn't a Daylio backup."
const val DAYLIO_DAMAGED = "This Daylio backup is damaged or incomplete."

/** A Daylio file the import refuses. The message is fit to show the user. */
class DaylioFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Decodes a Daylio backup's JSON member, plain or base64. */
object DaylioCodec {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Throws [DaylioFormatException] only: [DAYLIO_NOT_A_BACKUP] when the bytes are neither JSON
     * nor base64 JSON, [DAYLIO_DAMAGED] when a required field is missing or a reference (mood,
     * activity, activity group, asset) points at nothing.
     */
    fun decode(bytes: ByteArray): DaylioDocument {
        val text = jsonText(bytes) ?: throw DaylioFormatException(DAYLIO_NOT_A_BACKUP)
        val doc = try {
            json.decodeFromString(DaylioDocument.serializer(), text)
        } catch (e: SerializationException) {
            throw DaylioFormatException(DAYLIO_DAMAGED, e)
        } catch (e: IllegalArgumentException) {
            throw DaylioFormatException(DAYLIO_DAMAGED, e)
        }
        validate(doc)
        return doc
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun jsonText(bytes: ByteArray): String? {
        val plain = bytes.decodeToString()
        if (plain.trimStart().startsWith("{")) return plain
        val decoded = try {
            Base64.Mime.decode(bytes)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return decoded.decodeToString().takeIf { it.trimStart().startsWith("{") }
    }

    private fun validate(doc: DaylioDocument) {
        val moods = doc.customMoods.associateBy { it.id }
        val tags = doc.tags.mapTo(HashSet()) { it.id }
        val groups = doc.tagGroups.mapTo(HashSet()) { it.id }
        val assets = doc.assets.mapTo(HashSet()) { it.id }
        fun check(ok: Boolean) {
            if (!ok) throw DaylioFormatException(DAYLIO_DAMAGED)
        }
        doc.customMoods.forEach { it.face() }
        doc.tags.forEach { check(it.groupId in groups) }
        doc.dayEntries.forEach { e ->
            check(e.mood in moods)
            check(e.tags.all { it in tags })
            check(e.assets.all { it in assets })
        }
    }
}
