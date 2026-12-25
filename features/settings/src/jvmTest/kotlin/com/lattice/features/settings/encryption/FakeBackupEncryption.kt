package com.lattice.features.settings.encryption

import com.lattice.core.data.backup.BackupEncryption
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.SecretCheck
import com.lattice.core.data.util.DataResult
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow

/** Encryption with [password] and [code] in memory. [gate] holds every slow call; [failure] is what they give instead. */
class FakeBackupEncryption(on: Boolean = false, private val now: Instant = Instant.parse("2026-12-04T12:00:00Z")) : BackupEncryption {
    override val state = MutableStateFlow<EncryptionState>(if (on) EncryptionState.On(now, now) else EncryptionState.Off)
    var password: String? = "the old password".takeIf { on }
    var code: String? = "0000-0000-0000-0000-0000-0001".takeIf { on }
    var gate: CompletableDeferred<Unit>? = null
    var failure: Throwable? = null
    var codesMade = 0
        private set

    override fun newRecoveryCode(): String {
        codesMade++
        return "7K3M-9QXT-2VBH-WN5R-C8JD-P40$codesMade"
    }

    override suspend fun setUp(password: String, recoveryCode: String) = slowly {
        this.password = password
        code = recoveryCode
        state.value = EncryptionState.On(now, now)
    }

    override suspend fun check(secret: String) = slowly { if (secret == password || secret == code) SecretCheck.RIGHT else SecretCheck.WRONG }

    override suspend fun checkPassword(password: String) = slowly {
        when (password) {
            this.password -> SecretCheck.RIGHT
            code -> SecretCheck.PASSWORD_NEEDED
            else -> SecretCheck.WRONG
        }
    }

    override suspend fun changePassword(secret: String, password: String) = slowly {
        if (secret == this.password || secret == code) {
            this.password = password
            SecretCheck.RIGHT
        } else {
            SecretCheck.WRONG
        }
    }

    override suspend fun turnOff() = slowly { state.value = EncryptionState.Off }

    private suspend fun <T> slowly(work: () -> T): DataResult<T> {
        gate?.await()
        return failure?.let { DataResult.Error(it) } ?: DataResult.Success(work())
    }
}
