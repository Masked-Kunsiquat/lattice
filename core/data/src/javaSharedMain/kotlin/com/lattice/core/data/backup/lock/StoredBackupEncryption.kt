package com.lattice.core.data.backup.lock

import com.lattice.core.data.backup.BackupEncryption
import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupProblem
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.EncryptionUnreadableException
import com.lattice.core.data.backup.SecretCheck
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.io.encoding.Base64
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What an export asks and an import gives, beside [BackupEncryption] for the screens. */
interface ExportLocks {
    /** The locks to encrypt with, null only when encryption is off. Throws [EncryptionUnreadableException] when it is on and broken. */
    suspend fun current(): BackupLocks?

    /** Takes over a restored backup's [locks], unless encryption is on here already. What it returns puts back what was there. */
    suspend fun adopt(locks: BackupLocks): suspend () -> Unit
}

/**
 * [BackupEncryption] kept in [file]: the public half and the two locked copies, nothing that opens a
 * backup. **No file means off; a file that can't be read means on and broken**, never off. So the file
 * is written whole (a `.tmp`, synced, then moved over it) and starts with a checksum: one changed letter
 * in a lock would otherwise only show on the day a backup is needed and does not open.
 */
class StoredBackupEncryption(private val file: File, private val clock: AppClock, private val lock: BackupLock = BackupLock()) :
    BackupEncryption,
    ExportLocks {
    private val changes = Mutex()
    private val known = MutableStateFlow<EncryptionState?>(null)

    override val state: Flow<EncryptionState> = flow {
        // What couldn't be read is tried again: it may have been a passing failure.
        if (known.value.let { it == null || it == EncryptionState.Unreadable }) changes.withLock { withContext(Dispatchers.IO) { readState() } }
        emitAll(known.filterNotNull())
    }

    override fun newRecoveryCode(): String = BackupLock.newRecoveryCode()

    override suspend fun setUp(password: String, recoveryCode: String): DataResult<Unit> = change {
        val now = clock.now()
        // A new code is not a new start: it has been on since then.
        val since = (readState() as? EncryptionState.On)?.since ?: now
        write(Stored.of(lock.make(password, recoveryCode), since = since, checked = now))
    }

    override suspend fun check(secret: String): DataResult<SecretCheck> = opening(secret) { stored, _ -> write(stored.checked(clock.now())) }

    override suspend fun checkPassword(password: String): DataResult<SecretCheck> =
        opening(password, passwordOnly = true) { stored, _ -> write(stored.checked(clock.now())) }

    override suspend fun changePassword(secret: String, password: String): DataResult<SecretCheck> = opening(secret) { stored, key ->
        write(Stored.of(lock.changePassword(stored.locks(), key, password), since = stored.since(), checked = clock.now()))
    }

    override suspend fun turnOff(): DataResult<Unit> = change {
        Files.deleteIfExists(file.toPath())
        known.value = EncryptionState.Off
    }

    override suspend fun current(): BackupLocks? = changes.withLock {
        withContext(Dispatchers.IO) { read()?.locks() }
    }

    override suspend fun adopt(locks: BackupLocks): suspend () -> Unit = withContext(NonCancellable + Dispatchers.IO) {
        changes.withLock {
            if (readState() is EncryptionState.On) return@withContext {}
            val before = if (Files.notExists(file.toPath())) null else file.readBytes()
            val now = clock.now()
            write(Stored.of(locks, since = now, checked = now))
            return@withContext { putBack(before) }
        }
    }

    private suspend fun putBack(before: ByteArray?) = withContext(NonCancellable + Dispatchers.IO) {
        changes.withLock {
            if (before == null) Files.deleteIfExists(file.toPath()) else write(before)
            readState()
        }
        Unit
    }

    /** Opens the stored locks with [secret] and runs [then] if that worked. */
    private suspend fun opening(secret: String, passwordOnly: Boolean = false, then: (Stored, BackupKey) -> Unit): DataResult<SecretCheck> = change {
        val stored = checkNotNull(read()) { "Encryption is off" }
        val locks = stored.locks()
        when (val opened = lock.open(locks.password, locks.recoveryCode, secret)) {
            Unlocking.Wrong -> SecretCheck.WRONG

            Unlocking.NotEnoughMemory -> SecretCheck.NOT_ENOUGH_MEMORY

            // The code may have been chosen as the password too: then it opens that lock as well.
            is Unlocking.Opened -> if (passwordOnly && !opened.byPassword && lock.open(locks.password, locks.password, secret) !is Unlocking.Opened) {
                SecretCheck.PASSWORD_NEEDED
            } else {
                then(stored, opened.key)
                SecretCheck.RIGHT
            }
        }
    }

    /** One change at a time, off the main thread. Once begun it finishes: a page left mid-way must not leave it half done. */
    private suspend fun <T> change(block: () -> T): DataResult<T> = withContext(NonCancellable + Dispatchers.Default) {
        changes.withLock {
            try {
                DataResult.Success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DataResult.Error(e as? AppError ?: AppError.Unexpected(e))
            } catch (e: OutOfMemoryError) {
                DataResult.Error(BackupFormatException(BackupProblem.NOT_ENOUGH_MEMORY, cause = e))
            }
        }
    }

    private fun readState(): EncryptionState {
        val state = try {
            read()?.let { EncryptionState.On(it.since(), Instant.fromEpochMilliseconds(it.checkedMs)) } ?: EncryptionState.Off
        } catch (_: EncryptionUnreadableException) {
            EncryptionState.Unreadable
        }
        known.value = state
        return state
    }

    /** Null only when there is no file. A failure is told to whoever watches [state] as well. */
    private fun read(): Stored? {
        if (Files.notExists(file.toPath())) return null
        try {
            val (sum, json) = file.readText().split('\n', limit = 2)
            require(sum == checksum(json)) { "checksum" }
            val stored = Json.decodeFromString(Stored.serializer(), json)
            val locks = stored.locks()
            require(stored.version == VERSION && BackupLock.isPublicHalf(locks.publicHalf)) { "contents" }
            require(BackupLock.isWholeLock(locks.password) && BackupLock.isWholeLock(locks.recoveryCode)) { "locks" }
            return stored
        } catch (e: Exception) {
            known.value = EncryptionState.Unreadable
            throw EncryptionUnreadableException(e)
        }
    }

    private fun write(stored: Stored) {
        val json = Json.encodeToString(Stored.serializer(), stored)
        write("${checksum(json)}\n$json".toByteArray())
        readState()
    }

    private fun write(bytes: ByteArray) {
        val tmp = File(file.path + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun checksum(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    @Serializable
    private data class Stored(
        val version: Int,
        val publicHalf: String,
        val password: String,
        val recoveryCode: String,
        val sinceMs: Long,
        val checkedMs: Long,
    ) {
        fun locks() = BackupLocks(publicHalf, Base64.decode(password), Base64.decode(recoveryCode))

        fun since() = Instant.fromEpochMilliseconds(sinceMs)

        fun checked(at: Instant) = copy(checkedMs = at.toEpochMilliseconds())

        companion object {
            fun of(locks: BackupLocks, since: Instant, checked: Instant) = Stored(
                VERSION,
                locks.publicHalf,
                Base64.encode(locks.password),
                Base64.encode(locks.recoveryCode),
                since.toEpochMilliseconds(),
                checked.toEpochMilliseconds(),
            )
        }
    }

    private companion object {
        const val VERSION = 1
    }
}
