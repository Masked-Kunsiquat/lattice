package com.lattice.backup

import kotlinx.datetime.LocalDate

private const val PREFIX = "lattice-backup-"
private const val SUFFIX = ".json"

/** Matches exactly `lattice-backup-YYYY-MM-DD.json`: no `.tmp`, no copies like `(1)`, no export files. */
private val BACKUP_NAME = Regex("""lattice-backup-(\d{4}-\d{2}-\d{2})\.json""")

/** The file the backup for [date] is written to. */
fun backupFileName(date: LocalDate): String = "$PREFIX$date$SUFFIX"

/**
 * Which of [names] to delete so only the newest [keep] backups remain. Only names of exactly the
 * form `lattice-backup-YYYY-MM-DD.json` count; everything else (exports, `.tmp` files, other
 * files) is never returned. "Newest" is by the date in the name, not by modification time.
 */
fun filesToDelete(names: List<String>, keep: Int = 7): List<String> =
    names.mapNotNull { name -> BACKUP_NAME.matchEntire(name)?.let { it.groupValues[1] to name } }
        .sortedByDescending { it.first } // ISO dates sort as text
        .drop(keep)
        .map { it.second }
