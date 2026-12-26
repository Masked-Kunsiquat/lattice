package com.lattice.backup

import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupTooLargeException
import com.lattice.features.settings.GoogleCopy
import com.lattice.features.settings.PhoneBackupState
import com.lattice.features.settings.PhoneCopy
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.CRC32
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/** The folder under the app's files that Android may copy: `res/xml` names its two parts, and nothing else. */
internal const val PHONE_BACKUP = "phone-backup"

/** Taken along when moving to another phone: always whole. */
internal const val FOR_TRANSFER = "transfer"

/** For the Google account, which takes little: whole if that fits, else without photos. */
internal const val FOR_CLOUD = "cloud"

/** Under the 25 MB Android documents, with room for how it packs files. A smaller limit it reports counts instead ([PhoneBackupAgent]). */
internal const val CLOUD_LIMIT: Long = 24L * 1024 * 1024

private const val BACKUP = "lattice-backup-encrypted.zip"
private const val ABOUT = "about.txt"
private const val NO_PHOTOS = "no photos"
private const val MISSING = "missing "
private const val OLDER = "older"

/** How long a copy that has photos a new one can't read is kept in its place. */
private const val KEEP_BETTER_DAYS = 7

/**
 * The note that says whose the files are. Deleting it offers them again at the next start: done when the
 * journal here is lost, since the next backup would be of an empty one, and take their place.
 */
internal fun phoneBackupNote(private: File) = File(private, "phone-backup.note")

/** Whose the files are. No note, and yet there are files: Android brought them from another phone, and nobody has answered yet. */
private enum class Note { DECLINED, OWN }

/**
 * The encrypted backups Android itself carries (#195): to a new phone, and to the Google account. They
 * are the one thing in Lattice that Android may copy. On the phone they arrive at, they are there before
 * Lattice first opens, and wait until they are restored or declined: nothing here replaces them before.
 *
 * [root] is what Android copies; [private] holds what must stay on this phone: the note that tells its
 * own files from those that arrived, and half-written ones.
 */
internal class PhoneBackupFiles(private val root: File, private val private: File) {
    private val note = phoneBackupNote(private)
    private val drafts = File(private, "phone-backup-drafts")
    private val leftOut = File(private, "phone-backup.left-out")

    /** One [make] at a time: they share [drafts]. */
    private val making = Mutex()

    /** Held while files are put in place or taken away. */
    private val changes = Mutex()

    private fun backup(part: String) = File(File(root, part), BACKUP)

    /** What arrived, or what was made here: the whole one if both are there. */
    private fun newest(): File? = listOf(FOR_TRANSFER, FOR_CLOUD).map(::backup).firstOrNull(File::isFile)

    // A note that can't be read counts as declined: it is there, so the files were answered for.
    private fun note(): Note? = if (note.exists()) Note.entries.firstOrNull { it.name == note.readText() } ?: Note.DECLINED else null

    private fun write(value: Note) {
        val draft = File(private, "phone-backup.note.tmp")
        draft.writeText(value.name)
        if (!draft.renameTo(note)) throw IOException("the phone backup's note could not be written")
    }

    private fun waits(): Boolean = newest() != null && note() == null

    suspend fun state(): PhoneBackupState = changes.withLock {
        val file = newest() ?: return PhoneBackupState()
        val about = about(file)
        val copy = PhoneCopy(about.day, photos = about.photos != false)
        when (val whose = note()) {
            Note.OWN -> PhoneBackupState(made = copy, google = google(), photosLeftOut = lastLeftOut())
            else -> PhoneBackupState(arrived = copy, asks = whose == null)
        }
    }

    private fun lastLeftOut(): Int = try {
        leftOut.readText().toIntOrNull() ?: 0
    } catch (_: IOException) {
        0
    }

    private fun google(): GoogleCopy {
        val file = backup(FOR_CLOUD).takeIf(File::isFile) ?: return GoogleCopy.NONE
        val about = about(file)
        return when {
            about.older -> GoogleCopy.OLDER

            // Without a note: the whole one is in both places or it isn't.
            about.photos ?: (file.length() == backup(FOR_TRANSFER).length()) -> GoogleCopy.WHOLE

            else -> GoogleCopy.NO_PHOTOS
        }
    }

    /** What the note beside a backup says. All of it only informs: null where it isn't known. */
    private class About(val day: LocalDate? = null, val photos: Boolean? = null, val missing: Int? = null, val older: Boolean = false)

    /** The note beside [file], unless it is about another one: the two are not replaced in one step. */
    private fun about(file: File): About {
        val lines = try {
            File(file.parentFile, ABOUT).readLines()
        } catch (_: IOException) {
            return About()
        }
        if (lines.getOrNull(1) != fingerprint(file)) return About()
        return About(
            day = LocalDate.Formats.ISO.parseOrNull(lines[0]),
            photos = NO_PHOTOS !in lines,
            missing = lines.firstNotNullOfOrNull { line -> line.takeIf { it.startsWith(MISSING) }?.removePrefix(MISSING)?.toIntOrNull() } ?: 0,
            older = OLDER in lines,
        )
    }

    /** Tells one backup from another at a glance: its size, and its end, which holds the checksums of all that is in it. */
    private fun fingerprint(file: File): String {
        val end = ByteArray(minOf(file.length(), 1024L).toInt())
        RandomAccessFile(file, "r").use {
            it.seek(it.length() - end.size)
            it.readFully(end)
        }
        return "${file.length()} ${CRC32().apply { update(end) }.value}"
    }

    /** The backup that arrived. */
    fun arrived(): File = newest() ?: throw IOException("the backup is no longer there")

    /** It is not wanted now. It stays, and can still be restored, until the first backup made here takes its place. */
    suspend fun decline() = changes.withLock { if (waits()) write(Note.DECLINED) }

    /** It was restored: from now on the files are this phone's. */
    suspend fun restored() = changes.withLock { write(Note.OWN) }

    /** Deletes what was made here, since backups are no longer encrypted. What arrived stays. */
    suspend fun remove() {
        changes.withLock {
            if (note() == Note.OWN && !root.deleteRecursively()) throw IOException("the phone backup could not be deleted")
        }
        // What a run that was killed left behind may be readable, if encryption was turned off meanwhile.
        making.withLock { drafts.deleteRecursively() }
    }

    /**
     * Writes both backups with [export], dated [today], and puts each in place with one rename, so Android
     * never finds half of one. [export] returns how many photos it could not read. Does nothing while a
     * backup that arrived waits for an answer.
     *
     * - One over [cloudLimit] is never offered for the cloud: Android refuses it, and may then not have the
     *   earlier one either. If it doesn't fit even without photos, the earlier one stays, unless that is too
     *   large itself by now.
     * - One too large to restore ([BackupTooLargeException]) is not made at all; the one without photos still is.
     * - One that could not read more photos than the earlier one does not take its place for
     *   [KEEP_BETTER_DAYS]: nothing else here may have them, and the reason may pass. That is not for a
     *   journal that outgrew the cloud: its photos are fine here, and the writing should stay up to date.
     */
    suspend fun make(
        today: LocalDate,
        cloudLimit: Long,
        stillEncrypted: suspend () -> Boolean,
        export: suspend (photos: Boolean, BackupSink) -> Int,
    ) = making.withLock {
        if (changes.withLock { waits() }) return@withLock
        drafts.deleteRecursively()
        if (!drafts.mkdirs()) throw IOException("no room for the phone backup")
        try {
            // All that needs room is done before anything changes: after this it is renames.
            var missing = 0
            val whole = try {
                draft("whole") { missing = export(true, it) }
            } catch (_: BackupTooLargeException) {
                null
            }
            val fits = whole != null && whole.length() <= cloudLimit
            val forCloud = if (fits) whole.copyTo(File(drafts, "copy")) else draft("small") { val _ = export(false, it) }.takeIf { it.length() <= cloudLimit }
            changes.withLock {
                // Turned off while this ran: [remove] has been, and nothing may come after it.
                if (waits() || !stillEncrypted()) return@withLock
                // With nothing there yet, first: were it stopped halfway, these must not look like another phone's.
                if (newest() == null) write(Note.OWN)
                val keepsWhole = betterThere(FOR_TRANSFER, missing, today)
                val keepsCloud = betterThere(FOR_CLOUD, missing, today)
                leftOut.writeText("$missing")
                // The whole one first. Once it is there, whatever arrived and was declined may go.
                if (whole != null && !keepsWhole) place(whole, FOR_TRANSFER, about(today, whole, missing))
                if (whole != null && note() != Note.OWN) write(Note.OWN)
                when {
                    forCloud == null -> keepForCloud(cloudLimit)
                    !fits -> place(forCloud, FOR_CLOUD, about(today, forCloud) + "\n$NO_PHOTOS")
                    !keepsCloud -> place(forCloud, FOR_CLOUD, about(today, forCloud, missing))
                }
                if (note() != Note.OWN) write(Note.OWN)
            }
        } finally {
            drafts.deleteRecursively()
        }
    }

    private fun betterThere(part: String, missing: Int, today: LocalDate): Boolean {
        // What arrived and was declined goes with the first new one, as its owner was told.
        if (note() != Note.OWN) return false
        val there = backup(part).takeIf(File::isFile)?.let(::about) ?: return false
        val day = there.day ?: return false
        return there.photos == true && there.missing!! < missing && day.daysUntil(today) in 0..<KEEP_BETTER_DAYS
    }

    /** Nothing new fits the cloud: the earlier one stays, said to be older, unless Android would refuse that too. */
    private fun keepForCloud(cloudLimit: Long) {
        val file = backup(FOR_CLOUD).takeIf(File::isFile) ?: return
        if (file.length() > cloudLimit) {
            if (!file.delete()) throw IOException("the phone backup could not be deleted")
            return
        }
        val note = File(file.parentFile, ABOUT)
        val about = about(file)
        // A note about another file can't be added to: a new one says at least this much.
        if (!about.older) putNote(if (about.photos != null) note.readText() + "\n$OLDER" else "\n${fingerprint(file)}\n$OLDER", note)
    }

    private suspend fun draft(name: String, export: suspend (BackupSink) -> Unit): File {
        val file = File(drafts, name)
        file.outputStream().buffered().use { out -> export(BackupSink { bytes, offset, length -> out.write(bytes, offset, length) }) }
        return file
    }

    private fun about(day: LocalDate, file: File, missing: Int = 0) = "$day\n${fingerprint(file)}" + if (missing > 0) "\n$MISSING$missing" else ""

    private fun place(draft: File, part: String, about: String) {
        val target = backup(part)
        val folder = target.parentFile!!
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("no room for the phone backup")
        if (!draft.renameTo(target)) throw IOException("the phone backup could not be put in place")
        putNote(about, File(folder, ABOUT))
    }

    private fun putNote(text: String, to: File) {
        val draft = File(drafts, ABOUT).apply { writeText(text) }
        if (!draft.renameTo(to)) throw IOException("the phone backup's day could not be written")
    }
}
