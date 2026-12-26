package com.lattice.backup

import android.util.Log
import com.lattice.core.data.backup.BackupSink
import com.lattice.features.settings.ReadableDeleted
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex

private const val TAG = "BackupFolder"

/** Held by whatever changes the backup folder: two at once would delete each other's half-written files. */
internal val oneAtATime = Mutex()

/** A folder backups are written to: [SafFolder] on a phone, in memory in tests. [F] identifies a file. */
internal interface BackupFolder<F> {
    class Item<F>(val file: F, val name: String)

    /** Its files; never a folder in it. */
    fun list(): List<Item<F>>
    fun create(name: String, mime: String): F
    fun read(file: F): InputStream
    fun write(file: F): OutputStream

    /** False, or any exception, when it did not work. */
    fun rename(file: F, name: String): Boolean

    /** A file that is already gone is no error. */
    fun delete(file: F)
}

/**
 * Writes [finalName] by running [export] against a `.tmp`, puts it in place ([replaceBackup]) and
 * then applies retention. Returns what [export] returned (the photos left out). A failure before the
 * file is in place throws; retention is best effort, since the backup itself succeeded.
 *
 * A finished `.tmp` that could not be put in place may be the only full backup, so it stays until a
 * newer one is complete: the newest finished backup is never deleted. Nothing in the folder tells it
 * from a half-written one: [onFinished] is given its name once it is complete, before the old backup
 * goes, and a later run passes that name back as [finishedTmp]. Any other leftover is incomplete and
 * is deleted first, so leftovers never pile up.
 */
internal suspend fun <F> BackupFolder<F>.writeBackup(
    finalName: String,
    finishedTmp: String?,
    onFinished: suspend (tmpName: String) -> Unit,
    export: suspend (BackupSink) -> Int,
): Int {
    val existing = list() // the only listing of this run: retention reuses it
    existing.filter { isLeftoverTmp(it.name) && it.name != finishedTmp }.forEach { delete(it.file) }

    val tmpName = tmpNameFor(finalName, finishedTmp)
    // Not application/json: a provider may append an extension for a known type, which would
    // rename "x.json.tmp" to "x.json.tmp.json".
    val tmp = create(tmpName, "application/octet-stream")
    val leftOut = replaceBackup(
        writeTmp = {
            val result = write(tmp).use { out ->
                export(BackupSink { bytes, offset, length -> out.write(bytes, offset, length) }).also { out.flush() }
            }
            onFinished(tmpName)
            result
        },
        deleteTmp = { deleteQuietly(tmp) },
        deleteOld = { existing.filter { it.name == finalName }.forEach { delete(it.file) } },
        rename = { rename(tmp, finalName) },
        copy = {
            copyCompletedBackup(
                openSource = { read(tmp) },
                createTarget = { create(finalName, "application/zip") },
                openTarget = ::write,
                // A failed delete only leaves an old backup in the folder: the next run tries again.
                deleteTarget = ::deleteQuietly,
                deleteSource = { delete(tmp) },
            )
        },
    )

    try {
        // `existing` never holds the new file's final name once replaced; protect it anyway
        // (a name list that includes it would otherwise let a skewed clock delete today's file).
        val names = existing.map { it.name }.filter { it != finalName } + finalName
        val doomed = filesToDelete(names, protect = finalName).toSet()
        existing.filter { it.name in doomed || it.name == finishedTmp }.forEach { delete(it.file) }
    } catch (e: Exception) {
        Log.w(TAG, "retention failed; the backup was written", e)
    }
    return leftOut
}

/** How many backups in the folder anyone can read, once there is an encrypted one ([readableBackups]). */
internal fun <F> BackupFolder<F>.countReadable(): Int = readableBackups(list().map { it.name }).size

/** Deletes those. The folder is asked again after: what counts is what is still there. */
internal fun <F> BackupFolder<F>.deleteReadable(): ReadableDeleted {
    val items = list()
    val names = readableBackups(items.map { it.name }).toSet()
    // By file, not by name: Drive, for one, allows two files with the same name.
    val doomed = items.filter { it.name in names }.map { it.file }.toSet()
    doomed.forEach { deleteQuietly(it) }
    val left = list().count { it.file in doomed }
    return ReadableDeleted(deleted = doomed.size - left, left = left)
}

/** Deletes [file], ignoring any failure but cancellation (the callers say why that is safe). */
private fun <F> BackupFolder<F>.deleteQuietly(file: F) {
    try {
        delete(file)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Ignored on purpose.
    }
}

/**
 * Puts a new backup in place of the same day's old one and returns what [writeTmp] returned. The
 * old one goes only once the new `.tmp` is complete, and from then on nothing here deletes the
 * `.tmp`: it may be the only full backup. [rename] says whether it worked; one that throws, however
 * it does, counts as not, and the `.tmp` is then copied instead ([copy], never a second export).
 */
internal suspend fun <R> replaceBackup(
    writeTmp: suspend () -> R,
    deleteTmp: () -> Unit,
    deleteOld: () -> Unit,
    rename: () -> Boolean,
    copy: () -> Unit,
): R {
    val written = try {
        writeTmp()
    } catch (e: Exception) {
        deleteTmp()
        throw e
    }
    deleteOld()
    val renamed = try {
        rename()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
    if (!renamed) copy()
    return written
}

/**
 * Copies a completed backup ([openSource], the `.tmp`) into a new final file, for a provider that
 * cannot rename. A failed copy deletes the partial final file and keeps the source, which may be
 * the only complete backup; the source is deleted only after the copy succeeded.
 */
internal fun <T> copyCompletedBackup(
    openSource: () -> InputStream,
    createTarget: () -> T,
    openTarget: (T) -> OutputStream,
    deleteTarget: (T) -> Unit,
    deleteSource: () -> Unit,
) {
    openSource().use { input ->
        val target = createTarget()
        try {
            openTarget(target).use { out ->
                input.copyTo(out)
                out.flush()
            }
        } catch (e: Exception) {
            // Half a backup must never stay under the real name.
            deleteTarget(target)
            throw e
        }
    }
    deleteSource()
}
