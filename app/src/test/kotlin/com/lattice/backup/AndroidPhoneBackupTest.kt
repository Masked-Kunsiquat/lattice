package com.lattice.backup

import com.lattice.core.data.backup.BackupEncryption
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.EncryptionUnreadableException
import com.lattice.core.data.backup.ExportForm
import com.lattice.core.data.backup.ExportReport
import com.lattice.core.data.backup.PreparedImport
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Nothing anyone could read is ever put where Android copies from (#195). */
class AndroidPhoneBackupTest {
    @get:Rule val phone = TemporaryFolder()

    private val now = Instant.parse("2026-12-25T12:00:00Z")
    private val on = EncryptionState.On(now, now)
    private val encryption = object : BackupEncryption {
        override val state = MutableStateFlow<EncryptionState>(on)

        override fun newRecoveryCode() = error("not used")

        override suspend fun setUp(password: String, recoveryCode: String) = error("not used")

        override suspend fun check(secret: String) = error("not used")

        override suspend fun checkPassword(password: String) = error("not used")

        override suspend fun changePassword(secret: String, password: String) = error("not used")

        override suspend fun turnOff() = error("not used")
    }
    private val transfer = object : BackupTransfer {
        val asked = mutableListOf<Pair<ExportForm, Boolean>>()
        var encrypted = true

        override suspend fun export(form: ExportForm, photos: Boolean, sink: BackupSink): DataResult<ExportReport> {
            asked += form to photos
            sink.write(ByteArray(10), 0, 10)
            return DataResult.Success(ExportReport(photosLeftOut = 0, encrypted = encrypted))
        }

        override suspend fun prepareImport(source: BackupSource, secret: String?) = error("not used")

        override suspend fun commitImport(prepared: PreparedImport) = error("not used")

        override suspend fun discard(prepared: PreparedImport) = error("not used")
    }
    private val warnings = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val root by lazy { phone.root.resolve("phone-backup") }
    private val backup by lazy {
        PhoneBackupFiles(root, phone.newFolder("private")).let {
            AndroidPhoneBackup(it, { 5L }, transfer, encryption, null, FixedAppClock(now, TimeZone.UTC), warnings::add)
        }
    }

    @Test fun itAsksForEncryptedOnesOnly() = runBlocking {
        backup.make()
        assertEquals(listOf(ExportForm.AS_SET to true, ExportForm.AS_SET to false), transfer.asked) // 10 bytes are over the limit of 5
        assertEquals("2026-12-25", backup.state.value?.made?.day.toString())
    }

    @Test fun withoutEncryptionThereAreNone() {
        encryption.state.value = EncryptionState.Off
        runBlocking { backup.make() }
        encryption.state.value = EncryptionState.Unreadable
        assertThrows(EncryptionUnreadableException::class.java) { runBlocking { backup.make() } }
        assertTrue(transfer.asked.isEmpty())
        assertFalse(root.exists())
    }

    /** Turned off between the question and the export: what came out is readable, and must not stay. */
    @Test fun aReadableOneIsNeverPutInPlace() {
        transfer.encrypted = false
        assertThrows(IllegalStateException::class.java) { runBlocking { backup.make() } }
        assertFalse(root.exists())
    }

    /** CodeRabbit on #220: one failure must not stop it from following the next change. */
    @Test fun aFailedCleanUpIsNotTheEndOfFollowing() = runBlocking {
        backup.make()
        val note = phone.root.resolve("private/phone-backup.note")
        note.delete()
        note.mkdirs() // can't be read
        val following = launch(start = CoroutineStart.UNDISPATCHED) { backup.follow() }
        encryption.state.value = EncryptionState.Off
        withTimeout(10_000) { while (warnings.isEmpty()) delay(10) }
        assertTrue(following.isActive && root.exists())
        note.delete()
        note.writeText("OWN")
        encryption.state.value = on
        yield()
        encryption.state.value = EncryptionState.Off
        withTimeout(10_000) { while (root.exists()) delay(10) }
        following.cancel()
    }

    @Test fun turningEncryptionOffTakesThemAway() = runBlocking {
        backup.make()
        assertTrue(root.exists())
        val following = launch(start = CoroutineStart.UNDISPATCHED) { backup.follow() }
        encryption.state.value = EncryptionState.Unreadable
        assertTrue(root.exists())
        encryption.state.value = EncryptionState.Off
        withTimeout(10_000) { backup.state.first { it?.made == null } }
        assertFalse(root.exists())
        following.cancel()
    }
}
