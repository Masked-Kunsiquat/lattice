package com.lattice.core.data.daylio

import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.repository.dataCall
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlinx.datetime.LocalDate

/**
 * Creates a file named `name` with [mimeType] in the folder the owner picked and hands its writer
 * to `write` (streamed: never a whole ByteArray), then closes it.
 */
typealias CreateFile = suspend (name: String, mimeType: String, write: suspend (BackupSink) -> Unit) -> Unit

/** `daylio-<date>-<n>.<extension>`, for example `daylio-2022-05-03-1.m4a`. */
fun attachmentFileName(date: LocalDate, n: Int, extension: String): String = "daylio-$date-$n.$extension"

private fun mimeFor(extension: String): String = when (extension) {
    "mp4" -> "video/mp4"
    "m4a" -> "audio/mp4"
    "mov" -> "video/quicktime"
    "3gp" -> "video/3gpp"
    else -> "application/octet-stream"
}

/**
 * How many attachments that aren't photos some entry of [backup] uses, each zip member once: what
 * [saveOtherAttachments] would write. Needs only the backup, never the journal, so a backup
 * already imported can still offer them (#102).
 */
fun otherAttachmentCount(backup: DaylioBackup): Int =
    backup.document.dayEntries.flatMap { it.assets }.distinct().mapNotNull { backup.assets[it] }
        .filter { it.kind == AssetKind.OTHER }.distinctBy { it.path }.size

/**
 * Copies every attachment that isn't a photo (videos, audio…) out of the `.daylio` file through
 * [create], unencrypted: only on the owner's request, into a folder they picked. Each is named by
 * the local date of the first entry (in time order) that holds it, numbered from 1 per date.
 * Each member path is written once, and at most [cap] bytes are written in all (a member that
 * inflates past it stops the copy with [DaylioProblem.DAMAGED]).
 *
 * [done] holds the member paths this folder already has: they are skipped, and each one saved is
 * added, so a retry after a failure partway writes no file twice (#186). Returns how many the
 * folder now holds.
 */
suspend fun saveOtherAttachments(
    backup: DaylioBackup,
    open: OpenFile,
    zip: ZipWalker,
    create: CreateFile,
    done: MutableSet<String> = mutableSetOf(),
    cap: Long = DAYLIO_ZIP_CAP,
): DataResult<Int> = dataCall {
    val names = LinkedHashMap<String, Pair<String, String>>() // member path -> (file name, mime)
    val perDate = HashMap<LocalDate, Int>()
    for (entry in backup.document.dayEntries.sortedBy { it.datetime }) {
        for (id in entry.assets) {
            val asset = backup.assets[id] ?: continue
            // Asset rows sharing a checksum share a member: named once, by the first entry that uses it.
            if (asset.kind != AssetKind.OTHER || asset.path in names) continue
            val n = (perDate[entry.localDate] ?: 0) + 1
            perDate[entry.localDate] = n
            names[asset.path] = attachmentFileName(entry.localDate, n, asset.extension) to mimeFor(asset.extension)
        }
    }
    // Numbered first, so a retry gives the rest the names they would have had.
    names.keys.removeAll(done)
    if (names.isEmpty()) return@dataCall done.size
    var written = 0L
    try {
        open { source ->
            zip.walk(source) { path, member ->
                val (name, mime) = names.remove(path) ?: return@walk
                create(name, mime) { sink ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = member.read(buffer)
                        if (n < 0) break
                        if (n == 0) continue
                        if (written + n > cap) throw DaylioFormatException(DaylioProblem.DAMAGED)
                        sink.write(buffer, 0, n)
                        written += n
                    }
                }
                done += path
            }
        }
        // A selected member the second read didn't find: the file changed since it was read.
        if (names.isNotEmpty()) throw DaylioFormatException(DaylioProblem.DAMAGED)
    } catch (e: DaylioFormatException) {
        throw AppError.ValidationError.DaylioRefused(e.problem)
    }
    done.size
}
