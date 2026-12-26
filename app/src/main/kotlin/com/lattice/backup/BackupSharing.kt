package com.lattice.backup

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.time.AppClock
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How long a shared backup is kept: another app may still be uploading it. */
internal val KEEP_SHARED: Duration = 1.days

/**
 * Hands a backup to another app through Android's share sheet (#195). It is written to a folder in the
 * cache that nothing else uses, and only that folder is open to the app that is picked, to read.
 */
class BackupSharing(context: Context, private val clock: AppClock) {
    private val context = context.applicationContext
    private val files = SharedFiles(File(this.context.cacheDir, "shared-backup"))

    /** Runs [write] into a file called [name], then asks where to send it. A failure leaves no file. */
    suspend fun share(name: String, write: suspend (BackupSink) -> Unit) {
        val file = withContext(Dispatchers.IO) { files.write(name, write) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.shared", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The share sheet's own preview reads it too: the grant travels with the clip.
        send.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** At start-up: deletes what was shared more than a day ago. */
    suspend fun sweep() = withContext(Dispatchers.IO) { files.sweep(clock.now()) }
}

/**
 * The files in [folder]: one at a time, since each is as large as the whole journal. Each is in a
 * folder of its own, so no path is used twice: an app that was given the last one can't read the next.
 */
internal class SharedFiles(private val folder: File) {
    suspend fun write(name: String, write: suspend (BackupSink) -> Unit): File {
        folder.listFiles()?.forEach { it.deleteRecursively() }
        val own = File(folder, UUID.randomUUID().toString())
        if (!own.mkdirs()) throw IOException("no room to prepare the backup")
        val file = File(own, name)
        try {
            file.outputStream().buffered().use { out -> write(BackupSink { bytes, offset, length -> out.write(bytes, offset, length) }) }
        } catch (e: Throwable) {
            own.deleteRecursively()
            throw e
        }
        return file
    }

    fun sweep(now: Instant) {
        folder.listFiles()?.filter { now - Instant.fromEpochMilliseconds(it.lastModified()) > KEEP_SHARED }?.forEach { it.deleteRecursively() }
    }
}
