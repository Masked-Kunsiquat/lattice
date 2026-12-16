package com.lattice.core.data.daylio

import com.lattice.core.data.backup.BackupSource

/** The cap on a whole `.daylio` zip, as for a Lattice backup. */
const val DAYLIO_ZIP_CAP: Long = 2L * 1024 * 1024 * 1024

/** The cap on the JSON member, as for `backup.json`. */
const val DAYLIO_JSON_CAP: Int = 64 * 1024 * 1024

/** The most a `.daylio` zip may inflate to in all, read or skipped (4 GB): a small zip of zeros can't keep the import busy. */
const val DAYLIO_INFLATED_CAP: Long = 4L * 1024 * 1024 * 1024

/** The most members a `.daylio` zip may hold (a real one holds one per attachment, plus the JSON). */
const val DAYLIO_MEMBER_CAP: Int = 100_000

/** The most characters of member names the reader keeps while it reads (8 M). */
const val DAYLIO_MEMBER_NAME_CHARS: Long = 8L * 1024 * 1024

/**
 * Opens the picked file and hands its [BackupSource] to the block, then closes it. It can be called
 * more than once: each call reads the file from the start (`DocumentActions.openDocument`'s reader).
 */
typealias OpenFile = suspend (suspend (BackupSource) -> Unit) -> Unit

/** Streams a zip's members in order. Throws [DaylioFormatException] when it isn't a readable zip. */
fun interface ZipWalker {
    suspend fun walk(source: BackupSource, visit: suspend (path: String, member: BackupSource) -> Unit)
}

enum class AssetKind { IMAGE, OTHER }

/** A Daylio attachment: its zip member, what it is, and the file extension its content implies. */
data class DaylioAsset(val id: Long, val path: String, val kind: AssetKind, val extension: String)

/** A checked Daylio backup: its document and every asset's member. Holds no photo bytes. */
data class DaylioBackup(val document: DaylioDocument, val assets: Map<Long, DaylioAsset>)

/**
 * Reads the file once: decodes the JSON member (the one named `*.daylio`; [jsonCap] bytes at most)
 * and records each other member's first 16 bytes to tell images from other attachments. Every asset
 * must have a member whose last path segment is its checksum. Throws [DaylioFormatException].
 */
suspend fun readDaylio(
    open: OpenFile,
    zip: ZipWalker,
    jsonCap: Int = DAYLIO_JSON_CAP,
    memberCap: Int = DAYLIO_MEMBER_CAP,
): DaylioBackup {
    var json: ByteArray? = null
    var members = 0
    val paths = HashSet<String>()
    var nameChars = 0L
    val heads = HashMap<String, Pair<String, ByteArray>>() // last segment -> (path, head)
    open { source ->
        zip.walk(source) { path, member ->
            // Every member's name is kept until the JSON is decoded: bound how many, and how long in all.
            nameChars += path.length
            if (++members > memberCap || nameChars > DAYLIO_MEMBER_NAME_CHARS) throw DaylioFormatException(DaylioProblem.DAMAGED)
            // Two members with one path: the importer could read a different copy from the one checked here.
            if (!paths.add(path)) throw DaylioFormatException(DaylioProblem.DAMAGED)
            if (path.endsWith(".daylio", ignoreCase = true)) {
                // Two backups in one file: which one is meant can't be told, so neither is used.
                if (json != null) throw DaylioFormatException(DaylioProblem.DAMAGED)
                json = member.readUpTo(jsonCap) ?: throw DaylioFormatException(DaylioProblem.DAMAGED)
            } else {
                heads[path.substringAfterLast('/')] = path to member.readHead(16)
            }
        }
    }
    val doc = DaylioCodec.decode(json ?: throw DaylioFormatException(DaylioProblem.NOT_A_BACKUP))
    val assets = doc.assets.associate { row ->
        val (path, head) = heads[row.checksum] ?: throw DaylioFormatException(DaylioProblem.DAMAGED)
        val (kind, ext) = sniff(head)
        row.id to DaylioAsset(row.id, path, kind, ext)
    }
    return DaylioBackup(doc, assets)
}

private val IMAGE_BRANDS = setOf("heic", "heix", "mif1", "msf1", "avif")

internal fun sniff(head: ByteArray): Pair<AssetKind, String> {
    fun at(i: Int) = if (i < head.size) head[i].toInt() and 0xFF else -1
    if (at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF) return AssetKind.IMAGE to "jpg"
    val png = intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    if (png.indices.all { at(it) == png[it] }) return AssetKind.IMAGE to "png"
    if (head.size >= 12 && head.decodeToString(4, 8) == "ftyp") {
        val brand = head.decodeToString(8, 12)
        return when {
            brand.lowercase() in IMAGE_BRANDS -> AssetKind.IMAGE to "heic"
            brand == "M4A " -> AssetKind.OTHER to "m4a"
            brand == "qt  " -> AssetKind.OTHER to "mov"
            brand.startsWith("3gp") -> AssetKind.OTHER to "3gp"
            else -> AssetKind.OTHER to "mp4"
        }
    }
    return AssetKind.OTHER to "bin"
}

/**
 * Reads the rest of the stream if it has at most [limit] bytes; null (having read [limit] + 1) otherwise.
 * The buffer doubles but never past [limit], and a buffer the data fills exactly is returned as is:
 * a member near the limit costs about 1.5× its size at the last growth, never a second full copy.
 * [onAllocate] sees each array's size (a test seam).
 */
internal fun BackupSource.readUpTo(limit: Int, onAllocate: (Int) -> Unit = {}): ByteArray? {
    fun alloc(size: Int) = ByteArray(size).also { onAllocate(size) }
    var out = alloc(minOf(limit, 64 * 1024))
    var size = 0
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        if (n == 0) continue
        if (size + n > limit) return null
        if (size + n > out.size) {
            val grown = alloc(maxOf(out.size * 2, size + n).coerceAtMost(limit))
            out.copyInto(grown, 0, 0, size)
            out = grown
        }
        buffer.copyInto(out, size, 0, n)
        size += n
    }
    return if (size == out.size) out else out.copyOf(size).also { onAllocate(size) }
}

/** The first [count] bytes (fewer if the stream is shorter). The rest is left unread. */
internal fun BackupSource.readHead(count: Int): ByteArray {
    val out = ByteArray(count)
    var size = 0
    val buffer = ByteArray(count)
    while (size < count) {
        val n = read(buffer)
        if (n < 0) break
        val take = minOf(n, count - size)
        buffer.copyInto(out, size, 0, take)
        size += take
    }
    return out.copyOf(size)
}
