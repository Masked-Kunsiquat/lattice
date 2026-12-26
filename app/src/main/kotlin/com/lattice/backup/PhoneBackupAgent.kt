package com.lattice.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.IOException

private const val LIMIT = "phone-backup.limit"

/** Kept free below a limit Android reports: it counts each file's header and padding too. */
private const val PACKING = 256L * 1024

/**
 * Android's backup of the files `res/xml` names. It only notes how much Android takes, so the next one
 * is made to fit ([cloudLimit]). Android runs it without [com.lattice.LatticeApp], so it uses nothing of Koin's.
 */
class PhoneBackupAgent : BackupAgent() {
    override fun onFullBackup(data: FullBackupDataOutput) {
        // A phone-to-phone transfer allows far more, which says nothing about the cloud. Before Android 9
        // the two can't be told apart; a limit noted too high is put right by the next one for the cloud.
        val transfer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER != 0
        if (!transfer) note(data.quota)
        super.onFullBackup(data)
    }

    override fun onQuotaExceeded(backupDataBytes: Long, quotaBytes: Long) {
        // It doesn't say what for: only a limit too low for a transfer is the cloud's.
        if (isCloudLimit(quotaBytes)) note(quotaBytes)
    }

    /**
     * What Android just put back came from elsewhere, also when Lattice was here already with files of its
     * own: without the note it is asked about, and kept until then.
     */
    override fun onRestoreFinished() {
        val _ = phoneBackupNote(noBackupFilesDir).delete()
    }

    private fun note(quota: Long) {
        if (quota <= 0) return
        try {
            File(noBackupFilesDir, LIMIT).writeText(quota.toString())
        } catch (_: IOException) {
            // Noted next time.
        }
    }

    // Only for key-value backups, which `fullBackupOnly` switches off.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit

    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit
}

internal fun isCloudLimit(quota: Long): Boolean = quota in 1..CLOUD_LIMIT

/** The most a backup for the cloud may take: [CLOUD_LIMIT], or less if Android said so. */
internal fun cloudLimit(context: Context): Long = cloudLimit(
    try {
        File(context.noBackupFilesDir, LIMIT).readText()
    } catch (_: IOException) {
        null
    },
)

internal fun cloudLimit(noted: String?): Long = noted?.trim()?.toLongOrNull()?.let { (it - PACKING).coerceIn(0, CLOUD_LIMIT) } ?: CLOUD_LIMIT
