package com.lattice.core.data.daylio

import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.CappedInputStream
import com.lattice.core.data.backup.SourceStream
import java.io.EOFException
import java.io.IOException
import java.io.PushbackInputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * [ZipWalker] over java.util.zip. On Android it first relaxes Android 14's zip path check (see
 * [ZipPaths]).
 */
class JavaZipWalker internal constructor(
    private val cap: Long,
    private val inflatedCap: Long = DAYLIO_INFLATED_CAP,
) : ZipWalker {
    constructor() : this(DAYLIO_ZIP_CAP)

    override suspend fun walk(source: BackupSource, visit: suspend (path: String, member: BackupSource) -> Unit) {
        ZipPaths.allowLeadingSlash()
        val counted = CappedInputStream(SourceStream(source), cap)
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

/** Android's check on zip entry names; see the Android side for why it is relaxed. */
internal expect object ZipPaths {
    fun allowLeadingSlash()
}

/** An error from reading a member's bytes: decided as the zip's own errors are. */
private class ZipReadFailure(override val cause: Exception) : RuntimeException(cause)

/** An error the visitor threw itself: rethrown unchanged, never read as a damaged file. */
private class VisitorFailure(override val cause: Exception) : RuntimeException(cause)
