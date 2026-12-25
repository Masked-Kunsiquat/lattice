package com.lattice.core.data.backup

import java.io.IOException
import java.io.InputStream

/** A [BackupSource] as an [InputStream]. Closing it does not close the source, which belongs to the caller. */
internal class SourceStream(private val source: BackupSource) : InputStream() {
    private var scratch = ByteArray(0)

    override fun read(): Int {
        val one = ByteArray(1)
        return if (readSome(one) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (off == 0 && len == b.size) return readSome(b)
        if (scratch.size != len) scratch = ByteArray(len)
        val n = readSome(scratch)
        if (n > 0) System.arraycopy(scratch, 0, b, off, n)
        return n
    }

    /** Reads at least one byte or the end. A source that keeps returning 0 is an error, not a spin. */
    private fun readSome(buffer: ByteArray): Int {
        repeat(MAX_EMPTY_READS) {
            val n = source.read(buffer)
            if (n != 0) return n
        }
        throw IOException("The file stopped returning data")
    }

    private companion object {
        const val MAX_EMPTY_READS = 16
    }
}

/** Counts the bytes read and throws once more than [cap] have been read ([exceeded] is then true). */
internal class CappedInputStream(private val input: InputStream, private val cap: Long) : InputStream() {
    private var count = 0L
    var exceeded = false
        private set

    private fun add(n: Int) {
        if (n <= 0) return
        count += n
        if (count > cap) {
            exceeded = true
            throw IOException("The import is over its size cap")
        }
    }

    override fun read(): Int = input.read().also { if (it >= 0) add(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { add(it) }

    override fun close() = input.close()
}
