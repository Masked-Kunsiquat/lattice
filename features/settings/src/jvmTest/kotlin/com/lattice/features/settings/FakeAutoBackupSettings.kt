package com.lattice.features.settings

import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/** In-memory [AutoBackupSettings]. [simulateLost] does what the worker does when the folder is gone. */
class FakeAutoBackupSettings : AutoBackupSettings {
    private val folder = MutableStateFlow<String?>(null)
    private val last = MutableStateFlow<Instant?>(null)
    private val lost = MutableStateFlow(false)
    private val leftOut = MutableStateFlow(0)
    private val setAt = MutableStateFlow<Instant?>(null)
    private val failure = MutableStateFlow<Instant?>(null)
    private val encrypted = MutableStateFlow(false)
    var failNextSet: Exception? = null
    var failBackUpNow: Exception? = null
    val setCalls = mutableListOf<String?>()

    /** While true, every read fails (an unreadable preferences file). Checked when a read starts. */
    var failReads = false

    private fun <T> read(source: Flow<T>): Flow<T> = flow {
        if (failReads) throw IllegalStateException("unreadable")
        emitAll(source)
    }

    override val folderUri: Flow<String?> get() = read(folder)
    override val lastBackup: Flow<Instant?> get() = read(last)
    override val folderLost: Flow<Boolean> get() = read(lost)

    override val lastPhotosLeftOut: Flow<Int> get() = read(leftOut)
    override val folderSetAt: Flow<Instant?> get() = read(setAt)
    override val lastFailure: Flow<Instant?> get() = read(failure)
    override val lastEncrypted: Flow<Boolean> get() = read(encrypted)

    override suspend fun setFolder(uri: String?) {
        failNextSet?.let {
            failNextSet = null
            throw it
        }
        setCalls += uri
        folder.value = uri
        lost.value = false
    }

    var backUpNowCalls = 0
        private set

    /** What is in the folder, and how many of those refuse to go. */
    var readable = 0
    var stuck = 0
    var failReadable: Exception? = null

    override suspend fun readableBackups(folder: String): Int = failReadable?.let { throw it } ?: readable

    /** Set: a deletion waits for it, as it does for a backup under way. */
    var holdDelete: CompletableDeferred<Unit>? = null

    override suspend fun deleteReadableBackups(folder: String): ReadableDeleted {
        holdDelete?.await()
        if (folder != this.folder.value) return ReadableDeleted(0, 0)
        failReadable?.let { throw it }
        return ReadableDeleted(readable - stuck, stuck).also { readable = stuck }
    }

    override suspend fun backUpNow() {
        failBackUpNow?.let { throw it }
        backUpNowCalls++
    }

    fun simulateLost() {
        folder.value = null
        lost.value = true
    }
    fun simulateLeftOut(count: Int) {
        leftOut.value = count
    }
    fun simulateBackup(at: Instant, isEncrypted: Boolean = false) {
        last.value = at
        encrypted.value = isEncrypted
    }
    fun simulateFolder(uri: String, setAtTime: Instant) {
        folder.value = uri
        setAt.value = setAtTime
    }
    fun simulateFailure(at: Instant) {
        failure.value = at
    }
}
