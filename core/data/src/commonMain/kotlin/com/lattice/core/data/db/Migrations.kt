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

/** Version 2 to 3: the table `person_photos` (#128), nothing else. Its SQL is copied from `schemas/.../3.json`. */
internal val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `person_photos` (`person_id` INTEGER NOT NULL, `file_name` TEXT NOT NULL, " +
                "`width` INTEGER NOT NULL, `height` INTEGER NOT NULL, PRIMARY KEY(`person_id`), " +
                "FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_person_photos_file_name` ON `person_photos` (`file_name`)",
        )
    }
}
