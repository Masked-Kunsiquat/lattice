package com.lattice.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.Context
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
        note(data.quota)
        super.onFullBackup(data)
    }

    override fun onQuotaExceeded(backupDataBytes: Long, quotaBytes: Long) = note(quotaBytes)

    private fun note(quota: Long) {
        // A phone-to-phone transfer allows far more. That says nothing about the cloud.
        if (quota !in 1..CLOUD_LIMIT) return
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

/** The most a backup for the cloud may take: [CLOUD_LIMIT], or less if Android said so. */
internal fun cloudLimit(context: Context): Long = cloudLimit(
    try {
        File(context.noBackupFilesDir, LIMIT).readText()
    } catch (_: IOException) {
        null
    },
)

internal fun cloudLimit(noted: String?): Long = noted?.trim()?.toLongOrNull()?.let { (it - PACKING).coerceIn(0, CLOUD_LIMIT) } ?: CLOUD_LIMIT
