package com.lattice.core.data.db.testing

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.configureLatticeDatabase

/**
 * A fresh in-memory [LatticeDatabase] with the production callbacks (tracker seed, foreign keys),
 * for JVM tests in any module. Close it when done.
 */
fun inMemoryLatticeDatabase(): LatticeDatabase =
    Room.inMemoryDatabaseBuilder<LatticeDatabase>()
        .setDriver(BundledSQLiteDriver())
        .configureLatticeDatabase()
        .build()
