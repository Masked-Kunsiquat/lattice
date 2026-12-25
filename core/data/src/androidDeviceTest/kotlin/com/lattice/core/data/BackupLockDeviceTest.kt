package com.lattice.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lattice.core.data.backup.lock.BackupLock
import com.lattice.core.data.backup.lock.LockedBackup
import com.lattice.core.data.backup.lock.Unlocking
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** An encrypted backup made and opened on a phone, at the real cost of a password (#195): 128 MB must fit. */
@RunWith(AndroidJUnit4::class)
class BackupLockDeviceTest {
    @Test fun aPhoneMakesAndOpensOne() = runBlocking<Unit> {
        val code = BackupLock.newRecoveryCode()
        val locks = BackupLock().make("correct horse battery staple", code)
        val inside = Random(1).nextBytes(5_000_000)
        val file = ByteArrayOutputStream().also { out -> LockedBackup.write(out, locks).use { it.write(inside) } }.toByteArray()
        for (secret in listOf("correct horse battery staple", code.lowercase())) {
            val backup = LockedBackup.read(ByteArrayInputStream(file))
            val key = assertIs<Unlocking.Opened>(BackupLock().open(backup.password, backup.recoveryCode, secret)).key
            assertContentEquals(inside, backup.open(key) { it.readBytes() })
        }
        val backup = LockedBackup.read(ByteArrayInputStream(file))
        assertIs<Unlocking.Wrong>(BackupLock().open(backup.password, backup.recoveryCode, "correct horse battery stapler"))
    }
}
