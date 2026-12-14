package com.lattice.core.data.db

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** Version 1 to 2: the search index `entries_fts` (#39). Its SQL is copied from `schemas/.../2.json`. */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE VIRTUAL TABLE IF NOT EXISTS `entries_fts` USING FTS4(`text` TEXT NOT NULL, " +
                "tokenize=unicode61 `remove_diacritics=2`, content=`entries`)",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_occurred_at` ON `entries` (`occurred_at`)")
        // Indexes every existing entry from the content table in one pass.
        connection.execSQL("INSERT INTO entries_fts(entries_fts) VALUES('rebuild')")
    }
}
