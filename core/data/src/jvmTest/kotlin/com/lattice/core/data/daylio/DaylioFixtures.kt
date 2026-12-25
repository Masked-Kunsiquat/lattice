package com.lattice.core.data.daylio

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Invented Daylio data only: no real names, notes or photos. */
internal object DaylioFixtures {
    private val json = Json { encodeDefaults = true }

    val moods = (1..5).map { DaylioMood(id = it.toLong(), moodGroupId = it) }
    val groups = listOf(DaylioTagGroup(id = 1, name = "Spots", order = 1), DaylioTagGroup(id = 2, name = "Rest", order = 2))
    val tags = listOf(
        DaylioTag(id = 10, name = "park", groupId = 1, order = 1, state = 0),
        DaylioTag(id = 11, name = "6-8 hours", groupId = 2, order = 1, state = 0),
        DaylioTag(id = 12, name = "doze", groupId = 2, order = 2, state = 1),
    )

    fun entry(
        id: Long,
        datetime: Long,
        offset: Long = 0,
        mood: Long = 1,
        tags: List<Long> = emptyList(),
        note: String? = null,
        title: String? = null,
        assets: List<Long> = emptyList(),
    ): DaylioEntry {
        val local = java.time.Instant.ofEpochMilli(datetime + offset).atZone(java.time.ZoneOffset.UTC)
        return DaylioEntry(
            id = id, datetime = datetime, timeZoneOffset = offset,
            year = local.year, month = local.monthValue - 1, day = local.dayOfMonth,
            hour = local.hour, minute = local.minute,
            mood = mood, tags = tags, note = note, noteTitle = title, assets = assets,
        )
    }

    fun document(
        entries: List<DaylioEntry> = listOf(entry(1, 1_650_000_000_000L, tags = listOf(10))),
        assets: List<DaylioAssetRow> = emptyList(),
        tags: List<DaylioTag> = this.tags,
        groups: List<DaylioTagGroup> = this.groups,
    ) = DaylioDocument(dayEntries = entries, customMoods = moods, tags = tags, tagGroups = groups, assets = assets)

    fun jsonOf(doc: DaylioDocument): JsonObject = json.encodeToJsonElement(DaylioDocument.serializer(), doc).jsonObject

    fun bytes(doc: DaylioDocument, base64: Boolean = false): ByteArray = bytes(jsonOf(doc), base64)

    fun bytes(obj: JsonObject, base64: Boolean = false): ByteArray {
        val plain = obj.toString().encodeToByteArray()
        return if (base64) Base64.getEncoder().encode(plain) else plain
    }

    /** A `.daylio` zip: the JSON member plus [members] (path to bytes). */
    fun zip(doc: DaylioDocument, members: Map<String, ByteArray> = emptyMap(), base64: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("backup.daylio"))
            z.write(bytes(doc, base64))
            z.closeEntry()
            for ((path, data) in members) {
                z.putNextEntry(ZipEntry(path))
                z.write(data)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(12)
    val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(8)
    fun ftyp(brand: String): ByteArray = byteArrayOf(0, 0, 0, 0x18) + "ftyp".encodeToByteArray() + brand.encodeToByteArray() + ByteArray(4)

    fun checksum(c: Char): String = c.toString().repeat(32)
}
