package com.lattice.core.data.backup

import com.lattice.core.data.util.DataResult
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow

/** Whether backups are encrypted (#195). */
sealed interface EncryptionState {
    data object Off : EncryptionState

    /** On since [since]. [checkedAt]: when the password or the code was last seen to open them. */
    data class On(val since: Instant, val checkedAt: Instant) : EncryptionState

    /**
     * On, but what it needs can't be read any more. Nothing is backed up until it is set up again or
     * turned off: a backup must never quietly go back to being readable by anyone.
     */
    data object Unreadable : EncryptionState
}

/** What came of typing a password or a recovery code. */
enum class SecretCheck {
    RIGHT,
    WRONG,

    /** The recovery code was given where only the password will do. */
    PASSWORD_NEEDED,

    /** Checking needs up to 128 MB for a moment, and the phone could not give it. */
    NOT_ENOUGH_MEMORY,
}

/**
 * Turns the encryption of backups on and off and changes its password. The phone keeps only what can
 * lock a backup, never what opens one. Every call but [turnOff] and [newRecoveryCode] takes a second or more,
 * and up to 128 MB: [BackupProblem.NOT_ENOUGH_MEMORY] if [setUp] can't have it.
 */
interface BackupEncryption {
    val state: Flow<EncryptionState>

    /** A new code to show and then pass to [setUp]. Nothing is kept until then. */
    fun newRecoveryCode(): String

    /**
     * Encrypts every backup from now on with a new key, opened by [password] or [recoveryCode]. Both are
     * seen to open it first. Also how a new recovery code is taken into use, and how a lost password is
     * left behind: older encrypted files keep what they were locked with.
     */
    suspend fun setUp(password: String, recoveryCode: String): DataResult<Unit>

    /** Whether [secret], the password or the code, opens the backups made now; if so, notes the day. */
    suspend fun check(secret: String): DataResult<SecretCheck>

    /** As [check], but only the password will do: a new recovery code is locked beside it. */
    suspend fun checkPassword(password: String): DataResult<SecretCheck>

    /** Changes the password, given the current one or the code as [secret]. The code stays as it is. */
    suspend fun changePassword(secret: String, password: String): DataResult<SecretCheck>

    /** New backups are readable by anyone again. Files already encrypted stay so. */
    suspend fun turnOff(): DataResult<Unit>
}

/** Backups should be encrypted, but the settings for it can't be read ([EncryptionState.Unreadable]): nothing was written. */
class EncryptionUnreadableException(cause: Throwable? = null) : Exception("The backup encryption settings can't be read", cause)
