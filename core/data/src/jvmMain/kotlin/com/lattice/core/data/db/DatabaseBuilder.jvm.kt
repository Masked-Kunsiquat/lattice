package com.lattice.core.data.db

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File

/** A [LatticeDatabase] builder for [file] on the JVM (bundled driver). Call `build()` on it. */
fun getDatabaseBuilder(file: File): RoomDatabase.Builder<LatticeDatabase> =
    Room.databaseBuilder<LatticeDatabase>(name = file.absolutePath)
        .setDriver(BundledSQLiteDriver())
        .configureLatticeDatabase()
