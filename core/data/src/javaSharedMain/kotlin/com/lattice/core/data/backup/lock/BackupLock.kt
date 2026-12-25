package com.lattice.core.data.backup.lock

import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupProblem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.text.Normalizer
import kage.Age
import kage.crypto.mlkem.MlKem768X25519Identity
import kage.crypto.mlkem.MlKem768X25519Recipient
import kage.crypto.scrypt.ScryptIdentity
import kage.crypto.scrypt.ScryptRecipient
import kage.errors.CryptoException
import kage.errors.IncorrectIdentityException
import kage.errors.NoIdentitiesException
import kage.errors.ScryptIdentityException

/** The opened backup key. It opens every backup made for it: held only while in use, never stored or logged. */
class BackupKey internal constructor(internal val identity: MlKem768X25519Identity) {
    val publicHalf: String = identity.recipient().encodeToString()

    override fun toString(): String = "BackupKey"
}

/** What trying a password or a recovery code gave. */
sealed interface Unlocking {
    class Opened(val key: BackupKey) : Unlocking

    /** Neither copy opens with it. */
    data object Wrong : Unlocking

    /** Checking a password needs up to 128 MB for a moment, and this phone could not give it. */
    data object NotEnoughMemory : Unlocking
}

/**
 * Makes and opens the locks of an encrypted backup, in the age format (design:
 * `docs/superpowers/specs/2026-12-25-encrypted-backups-design.md`). The one place that touches the
 * age library, with [LockedBackup]: the format is a published standard, so another library could
 * take its place and still open every old backup.
 *
 * Every call here takes about a second and much memory, on purpose: that is what makes guessing slow.
 *
 * @param workFactor how hard one guess is, as a power of two (small in tests).
 */
class BackupLock(private val workFactor: Int = WORK_FACTOR) {
    /**
     * A new key locked with [password] and with [recoveryCode] (from [newRecoveryCode]). Both copies
     * are opened again before this returns, so a lock that would not open is never handed out.
     *
     * @throws OutOfMemoryError if the phone cannot give even the 64 MB it falls back to.
     */
    fun make(password: String, recoveryCode: String): BackupLocks {
        // [open] tidies what is typed: a code not written that way could never be opened again.
        require(recoveryCodeOf(recoveryCode) == recoveryCode) { "Not a recovery code" }
        val key = BackupKey(MlKem768X25519Identity.new())
        return checked(BackupLocks(key.publicHalf, lock(key, normalized(password)), lock(key, recoveryCode)), key, password, recoveryCode)
    }

    /** [locks] with a new [password], for the same [key]: the recovery code and older backups stay as they are. */
    fun changePassword(locks: BackupLocks, key: BackupKey, password: String): BackupLocks {
        require(key.publicHalf == locks.publicHalf) { "Another key's locks" }
        return checked(BackupLocks(locks.publicHalf, lock(key, normalized(password)), locks.recoveryCode), key, password, recoveryCode = null)
    }

    /**
     * Tries [secret] as the recovery code if it can be one (any case, dashes or not, O for 0, I or L
     * for 1), then as the password. Throws [BackupFormatException] if the copies themselves are damaged.
     */
    fun open(password: ByteArray, recoveryCode: ByteArray, secret: String): Unlocking =
        opening { recoveryCodeOf(secret)?.let { unlock(recoveryCode, it) } ?: unlock(password, normalized(secret)) }

    /** Tries [secret] as the password only, exactly as it was typed. */
    fun openPassword(password: ByteArray, secret: String): Unlocking = opening { unlock(password, normalized(secret)) }

    private fun opening(unlock: () -> BackupKey?): Unlocking = try {
        unlock()?.let { Unlocking.Opened(it) } ?: Unlocking.Wrong
    } catch (_: OutOfMemoryError) {
        Unlocking.NotEnoughMemory
    }

    /** [locks], once [password] and [recoveryCode] have each been seen to give [key]. */
    private fun checked(locks: BackupLocks, key: BackupKey, password: String, recoveryCode: String?): BackupLocks {
        check(unlock(locks.password, normalized(password))?.publicHalf == key.publicHalf) { "The password lock does not open" }
        if (recoveryCode != null) {
            check(unlock(locks.recoveryCode, recoveryCode)?.publicHalf == key.publicHalf) { "The recovery code lock does not open" }
        }
        return locks
    }

    private fun lock(key: BackupKey, secret: String): ByteArray = try {
        lock(key, secret, workFactor)
    } catch (_: OutOfMemoryError) {
        // Half the memory: a little easier to guess, and far better than no encryption.
        lock(key, secret, workFactor - 1)
    }

    private fun lock(key: BackupKey, secret: String, workFactor: Int): ByteArray {
        val out = ByteArrayOutputStream()
        Age.encryptStream(listOf(ScryptRecipient(secret.toByteArray(), workFactor)), out).use {
            it.write((key.identity.encodeToString() + "\n").toByteArray())
        }
        return out.toByteArray()
    }

    /** The key in [locked], or null if [secret] does not open it. */
    private fun unlock(locked: ByteArray, secret: String): BackupKey? {
        val plain = ByteArrayOutputStream()
        try {
            requireWholeLock(locked)
            Age.decryptStream(listOf(ScryptIdentity(secret.toByteArray(), MAX_WORK_FACTOR)), ByteArrayInputStream(locked), plain)
            val identity = Age.parseIdentities(ByteArrayInputStream(plain.toByteArray()).bufferedReader()).single()
            return BackupKey(identity as? MlKem768X25519Identity ?: throw damaged())
        } catch (e: BackupFormatException) {
            throw e
        } catch (e: Exception) {
            if (e.isWrongSecret()) return null
            throw damaged(e)
        }
    }

    /**
     * The library calls a misshapen lock a wrong password, so its shape is checked first. A lock asking
     * for more work than Lattice ever writes is refused too, not obeyed.
     */
    private fun requireWholeLock(locked: ByteArray) {
        if (!isWholeLock(locked)) throw damaged()
    }

    private fun Throwable.isWrongSecret(): Boolean = generateSequence(this) { it.cause }
        .any { it is IncorrectIdentityException || it is ScryptIdentityException || it is NoIdentitiesException }

    companion object {
        /** 2^17: 128 MB and about a second on a 2019 phone. OWASP's first choice for scrypt. */
        const val WORK_FACTOR = 17

        /** The most Lattice writes, so the most it reads. */
        internal const val MAX_WORK_FACTOR = 17

        /** Digits and capitals without I, L, O and U: none is read as another. */
        private const val CODE_LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val CODE_LENGTH = 24
        private const val CODE_GROUP = 4
        private val SCRYPT_LINE = Regex("""(?m)^-> scrypt [A-Za-z0-9+/]{22} ([1-9][0-9]*)\n[A-Za-z0-9+/]{43}$""")

        /** A new recovery code, `7K3M-9QXT-…`: 24 characters, 120 random bits. */
        fun newRecoveryCode(): String {
            val random = SecureRandom()
            return grouped(CharArray(CODE_LENGTH) { CODE_LETTERS[random.nextInt(CODE_LETTERS.length)] }.concatToString())
        }

        /** [typed] as a recovery code is written, or null if it can't be one. */
        fun recoveryCodeOf(typed: String): String? {
            val letters = typed.filterNot { it.isWhitespace() || it == '-' }.uppercase()
                .map {
                    if (it == 'O') {
                        '0'
                    } else if (it == 'I' || it == 'L') {
                        '1'
                    } else {
                        it
                    }
                }
            return grouped(letters.joinToString("")).takeIf { letters.size == CODE_LENGTH && letters.all { c -> c in CODE_LETTERS } }
        }

        /** True when [key] is a public half this library can encrypt for: what was stored is whole. */
        fun isPublicHalf(key: String): Boolean = try {
            MlKem768X25519Recipient.decode(key).encodeToString() == key
        } catch (_: Exception) {
            false
        }

        /** True when [locked] is shaped like a lock Lattice makes. Only the right secret can tell whether it opens. */
        internal fun isWholeLock(locked: ByteArray): Boolean = try {
            val header = Age.extractHeader(ByteArrayInputStream(locked)).decodeToString()
            val factor = SCRYPT_LINE.find(header)?.groupValues?.get(1)?.toIntOrNull()
            factor != null && factor <= MAX_WORK_FACTOR
        } catch (_: Exception) {
            false
        }

        private fun grouped(letters: String) = letters.chunked(CODE_GROUP).joinToString("-")

        /** One spelling for letters with accents, however the keyboard sends them. */
        private fun normalized(password: String): String = Normalizer.normalize(password, Normalizer.Form.NFC)

        internal fun damaged(cause: Throwable? = null) = BackupFormatException(BackupProblem.DAMAGED_ZIP, cause = cause)
    }
}
