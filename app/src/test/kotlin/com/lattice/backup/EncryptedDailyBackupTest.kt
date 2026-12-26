package com.lattice.backup

import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.EncryptionUnreadableException
import com.lattice.core.data.backup.ExportForm
import com.lattice.core.data.backup.ExportReport
import com.lattice.core.data.backup.PreparedImport
import com.lattice.core.data.util.DataResult
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The daily backup must never write a readable file for someone who asked for encrypted ones (#195). */
class EncryptedDailyBackupTest {
    private val transfer = object : BackupTransfer {
        var result: DataResult<ExportReport> = DataResult.Loading
        val forms = mutableListOf<ExportForm>()

        override suspend fun export(form: ExportForm, photos: Boolean, sink: BackupSink): DataResult<ExportReport> {
            forms += form
            return result
        }

        override suspend fun prepareImport(source: BackupSource, secret: String?) = error("not used")

        override suspend fun commitImport(prepared: PreparedImport) = error("not used")

        override suspend fun discard(prepared: PreparedImport) = error("not used")
    }

    private fun exportAs(encrypted: Boolean, cameOut: Boolean): Int = runBlocking {
        transfer.result = DataResult.Success(ExportReport(photosLeftOut = 3, encrypted = cameOut))
        transfer.exportAs(encrypted) { _, _, _ -> }
    }

    @Test fun theSettingDecides() {
        val now = Instant.parse("2026-12-25T10:00:00Z")
        assertEquals(false, EncryptionState.Off.encrypts())
        assertEquals(true, EncryptionState.On(now, now).encrypts())
    }

    @Test fun settingsThatCantBeReadStopTheBackup() {
        assertThrows(EncryptionUnreadableException::class.java) { EncryptionState.Unreadable.encrypts() }
    }

    @Test fun itNeverAsksForAReadableFileItself() {
        assertEquals(3, exportAs(encrypted = true, cameOut = true))
        assertEquals(3, exportAs(encrypted = false, cameOut = false))
        assertEquals(listOf(ExportForm.AS_SET, ExportForm.AS_SET), transfer.forms)
    }

    /** Switched on or off between naming the file and writing it: the name would be wrong either way. */
    @Test fun aFileThatIsNotWhatItsNameSaysIsNotKept() {
        for (named in listOf(true, false)) assertThrows(IllegalStateException::class.java) { exportAs(encrypted = named, cameOut = !named) }
    }

    @Test fun aFailureIsPassedOn() {
        transfer.result = DataResult.Error(EncryptionUnreadableException())
        assertThrows(EncryptionUnreadableException::class.java) { runBlocking { transfer.exportAs(true) { _, _, _ -> } } }
    }
}
