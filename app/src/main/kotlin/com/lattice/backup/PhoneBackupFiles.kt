package com.lattice.backup

import com.lattice.core.data.backup.BackupSink
import com.lattice.features.settings.GoogleCopy
import com.lattice.features.settings.PhoneBackupState
import com.lattice.features.settings.PhoneCopy
import java.io.File
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate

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
        val copy = about(file)
        when (val whose = note()) {
            Note.OWN -> PhoneBackupState(made = copy, google = google(copy))
            else -> PhoneBackupState(arrived = copy, asks = whose == null)
        }
    }

    /** What there is for the cloud, beside the last one [made]. */
    private fun google(made: PhoneCopy): GoogleCopy {
        val file = backup(FOR_CLOUD).takeIf(File::isFile) ?: return GoogleCopy.NONE
        val copy = about(file)
        return when {
            copy.day != null && made.day != null && copy.day!! < made.day!! -> GoogleCopy.OLDER
            copy.photos -> GoogleCopy.WHOLE
            else -> GoogleCopy.NO_PHOTOS
        }
    }

    /**
     * What the note beside [file] says: its day, its size, and whether it lacks photos. It only informs, so
     * one that can't be read, or that is about another file (the size differs), just leaves the day out.
     */
    private fun about(file: File): PhoneCopy {
        val lines = try {
            File(file.parentFile, ABOUT).readLines()
        } catch (_: IOException) {
            emptyList()
        }
        if (lines.getOrNull(1) != "${file.length()}") return PhoneCopy(day = null, photos = true)
        return PhoneCopy(LocalDate.Formats.ISO.parseOrNull(lines[0]), photos = NO_PHOTOS !in lines)
    }

    /** The backup that arrived. */
    fun arrived(): File = newest() ?: throw IOException("the backup is no longer there")

    /** It is not wanted now. It stays, and can still be restored, until the first backup made here takes its place. */
    suspend fun decline() = changes.withLock { if (waits()) write(Note.DECLINED) }

    /** It was restored: from now on the files are this phone's. */
    suspend fun restored() = changes.withLock { write(Note.OWN) }

    /** Deletes what was made here, since backups are no longer encrypted. What arrived stays. */
    suspend fun remove() = changes.withLock { if (note() == Note.OWN) root.deleteRecursively() }

    /**
     * Writes both backups with [export], dated [today], and puts them in place with one rename each, so
     * Android never finds half of one. Does nothing while a backup that arrived waits for an answer.
     *
     * One over [cloudLimit] is never offered for the cloud: Android refuses it, and may then not have the
     * earlier one either. If it doesn't fit even without photos, the earlier one stays, unless that is
     * too large itself by now.
     */
    suspend fun make(
        today: LocalDate,
        cloudLimit: Long,
        stillEncrypted: suspend () -> Boolean,
        export: suspend (photos: Boolean, BackupSink) -> Unit,
    ) = making.withLock { makeBoth(today, cloudLimit, stillEncrypted, export) }

    private suspend fun makeBoth(
        today: LocalDate,
        cloudLimit: Long,
        stillEncrypted: suspend () -> Boolean,
        export: suspend (photos: Boolean, BackupSink) -> Unit,
    ) {
        if (changes.withLock { waits() }) return
        drafts.deleteRecursively()
        if (!drafts.mkdirs()) throw IOException("no room for the phone backup")
        try {
            val whole = draft("whole") { export(true, it) }
            val small = if (whole.length() <= cloudLimit) null else draft("small") { export(false, it) }.takeIf { it.length() <= cloudLimit }
            // All that needs room is done before anything changes: from here on it is renames.
            val copy = if (whole.length() <= cloudLimit) whole.copyTo(File(drafts, "copy")) else null
            changes.withLock {
                // Turned off while this ran: [remove] has been, and nothing may come after it.
                if (waits() || !stillEncrypted()) return
                // With nothing there yet, first: were it stopped halfway, these must not look like another phone's.
                if (newest() == null) write(Note.OWN)
                val forCloud = small ?: copy
                if (forCloud != null) {
                    place(forCloud, FOR_CLOUD, about(today, forCloud, photos = small == null))
                } else {
                    backup(FOR_CLOUD).takeIf { it.length() > cloudLimit }?.delete()
                }
                place(whole, FOR_TRANSFER, about(today, whole, photos = true))
                // What arrived and was declined is offered until both have taken its place.
                if (note() != Note.OWN) write(Note.OWN)
            }
        } finally {
            drafts.deleteRecursively()
        }
    }

    private suspend fun draft(name: String, export: suspend (BackupSink) -> Unit): File {
        val file = File(drafts, name)
        file.outputStream().buffered().use { out -> export(BackupSink { bytes, offset, length -> out.write(bytes, offset, length) }) }
        return file
    }

    private fun about(day: LocalDate, file: File, photos: Boolean) = "$day\n${file.length()}" + if (photos) "" else "\n$NO_PHOTOS"

    private fun place(draft: File, part: String, about: String) {
        val target = backup(part)
        val folder = target.parentFile!!
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("no room for the phone backup")
        if (!draft.renameTo(target)) throw IOException("the phone backup could not be put in place")
        val note = File(drafts, ABOUT).apply { writeText(about) }
        if (!note.renameTo(File(folder, ABOUT))) throw IOException("the phone backup's day could not be written")
    }
}
