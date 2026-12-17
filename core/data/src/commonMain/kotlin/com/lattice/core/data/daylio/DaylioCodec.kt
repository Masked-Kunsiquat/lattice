package com.lattice.core.data.daylio

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Why a Daylio import refuses (#110): a code, never copy. The settings screen words each one.
 * [aboutTheFile]: the problem is the file itself, so the screen goes back to choosing a file;
 * otherwise it keeps the mapping, so a retry doesn't mean redoing every row.
 */
enum class DaylioProblem(val aboutTheFile: Boolean) {
    NOT_A_BACKUP(true),
    DAMAGED(true),
    ALREADY_IMPORTED(true),
    TOO_MUCH_PHOTO_DATA(true),
    PHOTOS_NOT_READY(false),
    SLEEP_MISSING(false),
}

/** A Daylio file the import refuses, and why. */
class DaylioFormatException(val problem: DaylioProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/** Decodes a Daylio backup's JSON member, plain or base64. */
object DaylioCodec {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Throws [DaylioFormatException] only: [DaylioProblem.NOT_A_BACKUP] when the bytes are neither JSON
     * nor base64 JSON, [DaylioProblem.DAMAGED] when a required field is missing or a reference (mood,
     * activity, activity group, asset) points at nothing.
     */
    fun decode(bytes: ByteArray): DaylioDocument {
        val text = jsonText(bytes) ?: throw DaylioFormatException(DaylioProblem.NOT_A_BACKUP)
        val doc = try {
            json.decodeFromString(DaylioDocument.serializer(), text)
        } catch (e: SerializationException) {
            throw DaylioFormatException(DaylioProblem.DAMAGED, e)
        } catch (e: IllegalArgumentException) {
            throw DaylioFormatException(DaylioProblem.DAMAGED, e)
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
            if (!ok) throw DaylioFormatException(DaylioProblem.DAMAGED)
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
