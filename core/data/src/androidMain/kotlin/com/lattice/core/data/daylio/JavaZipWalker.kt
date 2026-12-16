package com.lattice.core.data.daylio

import android.os.Build
import androidx.annotation.RequiresApi
import com.lattice.core.data.backup.BackupSource
import dalvik.system.ZipPathValidator
import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ensureActive
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * [ZipWalker] over java.util.zip. The same walker exists in androidMain and jvmMain (core/data has
 * no shared JVM source set): change both together. The Android copy also relaxes Android 14's zip
 * path check (see [ZipPaths]).
 */
class JavaZipWalker internal constructor(
    private val cap: Long,
    private val inflatedCap: Long = DAYLIO_INFLATED_CAP,
) : ZipWalker {
    constructor() : this(DAYLIO_ZIP_CAP)

    override suspend fun walk(source: BackupSource, visit: suspend (path: String, member: BackupSource) -> Unit) {
        ZipPaths.allowLeadingSlash()
        val counted = CountingStream(SourceStream(source), cap)
        val input = PushbackInputStream(counted, 2)
        try {
            val head = ByteArray(2)
            var n = 0
            while (n < 2) {
                val r = input.read(head, n, 2 - n)
                if (r < 0) break
                n += r
            }
            if (n > 0) input.unread(head, 0, n)
            if (n < 2 || head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) {
                throw DaylioFormatException(DaylioProblem.NOT_A_BACKUP)
            }
            // Closing the zip releases its Inflater; the source itself belongs to the caller (SourceStream.close does nothing).
            ZipInputStream(input).use { zip ->
                var inflated = 0L
                fun count(n: Int): Int {
                    if (n > 0) {
                        inflated += n
                        if (inflated > inflatedCap) throw DaylioFormatException(DaylioProblem.DAMAGED)
                    }
                    return n
                }
                val skip = ByteArray(64 * 1024)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) {
                        // The member's own read errors are the zip's (damaged); anything else the
                        // visitor throws (a folder refusing a file) is its own and passes through as is.
                        val member = BackupSource { buffer ->
                            try {
                                count(zip.read(buffer).coerceAtLeast(-1))
                            } catch (e: IOException) {
                                throw ZipReadFailure(e)
                            } catch (e: IllegalArgumentException) {
                                throw ZipReadFailure(e)
                            }
                        }
                        try {
                            visit(entry.name, member)
                        } catch (e: ZipReadFailure) {
                            throw e
                        } catch (e: DaylioFormatException) {
                            throw e
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            throw VisitorFailure(e)
                        }
                    }
                    // Drain what the visitor left here, under the same budget and cancellably, rather
                    // than letting nextEntry inflate it unbounded.
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (count(zip.read(skip)) < 0) break
                    }
                }
            }
        } catch (e: VisitorFailure) {
            throw e.cause
        } catch (e: ZipReadFailure) {
            val cause = e.cause
            if (cause is IOException && cause !is ZipException && cause !is EOFException && !counted.exceeded) throw cause
            throw DaylioFormatException(DaylioProblem.DAMAGED, cause)
        } catch (e: DaylioFormatException) {
            throw e
        } catch (e: ZipException) {
            throw DaylioFormatException(DaylioProblem.DAMAGED, e)
        } catch (e: EOFException) {
            throw DaylioFormatException(DaylioProblem.DAMAGED, e)
        } catch (e: IOException) {
            if (counted.exceeded) throw DaylioFormatException(DaylioProblem.DAMAGED, e)
            throw e
        } catch (e: IllegalArgumentException) {
            // ZipInputStream's answer to a malformed entry name.
            throw DaylioFormatException(DaylioProblem.DAMAGED, e)
        }
    }
}

/**
 * From API 34, for apps targeting 34+, `ZipInputStream.getNextEntry` throws `ZipException` for an
 * entry name that starts with `/` or contains `..` (the platform's default `ZipPathValidator`).
 * Daylio's photo members start with `/`, so every real backup would read as damaged. The callback
 * installed here (once, process-wide) still refuses any `..` segment and allows the leading `/`.
 * Lattice never extracts a file by an entry's name: the backup import matches each name exactly
 * (`ZipBackupTransfer`), and the Daylio import only compares the last path segment.
 */
internal object ZipPaths {
    @Volatile private var installed = false

    fun allowLeadingSlash() {
        if (installed || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        synchronized(this) {
            if (installed) return
            install()
            installed = true
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun install() {
        ZipPathValidator.setCallback(
            object : ZipPathValidator.Callback {
                override fun onZipEntryAccess(path: String) {
                    if (path.split('/', '\\').any { it == ".." }) throw ZipException("Invalid zip entry path")
                }
            },
        )
    }
}

/** An error from reading a member's bytes: decided as the zip's own errors are. */
private class ZipReadFailure(override val cause: Exception) : RuntimeException(cause)

/** An error the visitor threw itself: rethrown unchanged, never read as a damaged file. */
private class VisitorFailure(override val cause: Exception) : RuntimeException(cause)

private class SourceStream(private val source: BackupSource) : InputStream() {
    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val buffer = if (off == 0 && len == b.size) b else ByteArray(len)
        repeat(16) {
            val n = source.read(buffer)
            if (n != 0) {
                if (n > 0 && buffer !== b) System.arraycopy(buffer, 0, b, off, n)
                return n
            }
        }
        throw IOException("The file stopped returning data")
    }
}

private class CountingStream(private val input: InputStream, private val cap: Long) : InputStream() {
    private var count = 0L
    var exceeded = false
        private set

    private fun add(n: Int) {
        if (n <= 0) return
        count += n
        if (count > cap) {
            exceeded = true
            throw IOException("Over the size cap")
        }
    }

    override fun read(): Int = input.read().also { if (it >= 0) add(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { add(it) }
}
