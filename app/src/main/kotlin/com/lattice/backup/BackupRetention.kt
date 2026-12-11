package com.lattice.backup

import kotlinx.datetime.LocalDate

private const val PREFIX = "lattice-backup-"
private const val SUFFIX = ".zip"

/**
 * Matches exactly `lattice-backup-YYYY-MM-DD.zip` or `.json` (older versions wrote JSON): no
 * `.tmp`, no copies like `(1)`, no export files.
 */
private val BACKUP_NAME = Regex("""lattice-backup-(\d{4}-\d{2}-\d{2})\.(?:zip|json)""")

/** The file the backup for [date] is written to. */
fun backupFileName(date: LocalDate): String = "$PREFIX$date$SUFFIX"

/**
 * Which of [names] to delete so only the newest [keep] backups remain. Only names of exactly the
 * form `lattice-backup-YYYY-MM-DD.zip` or `.json` count, together; everything else (exports, `.tmp` files, other
 * files) is never returned. "Newest" is by the date in the name, not by modification time.
 *
 * [protect] (the file just written) is never returned and takes one of the [keep] places, so a
 * clock that went backwards cannot make the new backup the one that is deleted.
 */
fun filesToDelete(names: List<String>, keep: Int = 7, protect: String? = null): List<String> {
    val backups = names.mapNotNull { name -> BACKUP_NAME.matchEntire(name)?.let { it.groupValues[1] to name } }
    val protectedIsBackup = protect != null && backups.any { it.second == protect }
    return backups
        .filter { it.second != protect }
        .sortedByDescending { it.first } // ISO dates sort as text
        .drop(if (protectedIsBackup) (keep - 1).coerceAtLeast(0) else keep)
        .map { it.second }
}

enum class FailureOutcome { RETRY, LOST }

/**
 * What to do when the backup folder cannot be used. A missing persisted permission is lost at
 * once; any other failure is retried until the last attempt ([attempt] is zero-based), and only
 * then is the folder given up, so one transient provider error does not clear the setting.
 */
fun failureOutcome(permissionPresent: Boolean, attempt: Int, maxAttempts: Int): FailureOutcome = when {
    !permissionPresent -> FailureOutcome.LOST
    attempt + 1 >= maxAttempts -> FailureOutcome.LOST
    else -> FailureOutcome.RETRY
}
