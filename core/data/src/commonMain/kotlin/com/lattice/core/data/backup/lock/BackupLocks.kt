package com.lattice.core.data.backup.lock

/**
 * The backup key's two locked copies and its public half, which can only lock (#195). This is all the
 * phone keeps, and the locked copies travel in every backup: nothing here opens one without the
 * password or the recovery code.
 *
 * @property publicHalf an age recipient (`age1pq1…`).
 * @property password an age file holding the key, locked with the password.
 * @property recoveryCode the same, locked with the recovery code.
 */
class BackupLocks(val publicHalf: String, val password: ByteArray, val recoveryCode: ByteArray)
