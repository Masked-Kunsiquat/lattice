package com.lattice.core.data.db

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask

/** A [LatticeDatabase] builder for `lattice.db` in the documents directory (bundled driver). */
fun getDatabaseBuilder(): RoomDatabase.Builder<LatticeDatabase> =
    Room.databaseBuilder<LatticeDatabase>(name = documentDirectory() + "/" + LATTICE_DATABASE_NAME)
        .setDriver(BundledSQLiteDriver())
        .configureLatticeDatabase()

@OptIn(ExperimentalForeignApi::class)
private fun documentDirectory(): String {
    val directory: NSURL? = NSFileManager.defaultManager.URLForDirectory(
        directory = NSDocumentDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = false,
        error = null,
    )
    return requireNotNull(directory?.path) { "No documents directory" }
}
