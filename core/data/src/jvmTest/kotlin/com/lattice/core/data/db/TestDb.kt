package com.lattice.core.data.db

import com.lattice.core.data.db.testing.inMemoryLatticeDatabase

/** A fresh in-memory [LatticeDatabase] with the production callbacks (seed, foreign keys). */
fun inMemoryTestDb(): LatticeDatabase = inMemoryLatticeDatabase()
