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

/** Version 5 to 6: the table `entry_meanings` (#73), empty; the app fills it. Its SQL is copied from `schemas/.../6.json`. */
internal val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `entry_meanings` (`entry_id` INTEGER NOT NULL, `model` TEXT NOT NULL, `text_hash` INTEGER NOT NULL, " +
                "`numbers` BLOB NOT NULL, PRIMARY KEY(`entry_id`), " +
                "FOREIGN KEY(`entry_id`) REFERENCES `entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/** Version 4 to 5: the table `ignored_names` (#419), nothing else. Its SQL is copied from `schemas/.../5.json`. */
internal val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `ignored_names` (`key` TEXT NOT NULL, `name` TEXT NOT NULL, `ignored_at` INTEGER NOT NULL, PRIMARY KEY(`key`))",
        )
    }
}

/** Version 3 to 4: `person_handles.nickname` (#418), null for every handle there is. */
internal val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `person_handles` ADD COLUMN `nickname` TEXT")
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
