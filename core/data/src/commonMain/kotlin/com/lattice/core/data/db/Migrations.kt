package com.lattice.core.data.db

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Version 1 to 2: people memory (facts, dates, gifts, labels, links, stay in touch, snoozes).
 * The statements are copied from `schemas/.../2.json` so Room's schema validation passes; change
 * them only together with a new schema version. Room runs a migration inside one transaction, so
 * a failure part-way leaves the database at version 1.
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        V2_STATEMENTS.forEach { connection.execSQL(it) }
        seedPeopleMemory(connection)
    }
}

private val V2_STATEMENTS = listOf(
    "CREATE TABLE IF NOT EXISTS `detail_categories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `builtin_key` TEXT, `sort_order` INTEGER NOT NULL, `hidden` INTEGER NOT NULL)",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_detail_categories_builtin_key` ON `detail_categories` (`builtin_key`)",
    "CREATE TABLE IF NOT EXISTS `person_details` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `person_id` INTEGER NOT NULL, `category_id` INTEGER NOT NULL, `text` TEXT NOT NULL, `source_entry_id` INTEGER, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`category_id`) REFERENCES `detail_categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`source_entry_id`) REFERENCES `entries`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
    "CREATE INDEX IF NOT EXISTS `index_person_details_person_id` ON `person_details` (`person_id`)",
    "CREATE INDEX IF NOT EXISTS `index_person_details_category_id` ON `person_details` (`category_id`)",
    "CREATE INDEX IF NOT EXISTS `index_person_details_source_entry_id` ON `person_details` (`source_entry_id`)",
    "CREATE TABLE IF NOT EXISTS `person_dates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `person_id` INTEGER NOT NULL, `label` TEXT NOT NULL, `month` INTEGER NOT NULL, `day` INTEGER NOT NULL, `year` INTEGER, `repeats_yearly` INTEGER NOT NULL, `heads_up_days` INTEGER, `created_at` INTEGER NOT NULL, FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_person_dates_person_id` ON `person_dates` (`person_id`)",
    "CREATE TABLE IF NOT EXISTS `gifts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `person_id` INTEGER NOT NULL, `text` TEXT NOT NULL, `occasion` TEXT, `status` TEXT NOT NULL, `bought_on` TEXT, `given_on` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_gifts_person_id` ON `gifts` (`person_id`)",
    "CREATE TABLE IF NOT EXISTS `relationship_labels` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `builtin_key` TEXT, `sort_order` INTEGER NOT NULL)",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_relationship_labels_builtin_key` ON `relationship_labels` (`builtin_key`)",
    "CREATE TABLE IF NOT EXISTS `person_labels` (`person_id` INTEGER NOT NULL, `label_id` INTEGER NOT NULL, PRIMARY KEY(`person_id`, `label_id`), FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`label_id`) REFERENCES `relationship_labels`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_person_labels_label_id` ON `person_labels` (`label_id`)",
    "CREATE TABLE IF NOT EXISTS `person_links` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `person_a` INTEGER NOT NULL, `person_b` INTEGER NOT NULL, `label_a_to_b` TEXT NOT NULL, `label_b_to_a` TEXT NOT NULL, FOREIGN KEY(`person_a`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`person_b`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_person_links_person_a_person_b` ON `person_links` (`person_a`, `person_b`)",
    "CREATE INDEX IF NOT EXISTS `index_person_links_person_b` ON `person_links` (`person_b`)",
    "CREATE TABLE IF NOT EXISTS `stay_in_touch` (`person_id` INTEGER NOT NULL, `every_weeks` INTEGER NOT NULL, `enabled_at` INTEGER NOT NULL, PRIMARY KEY(`person_id`), FOREIGN KEY(`person_id`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE TABLE IF NOT EXISTS `snoozes` (`item_key` TEXT NOT NULL, `until` TEXT NOT NULL, PRIMARY KEY(`item_key`))",
)

/** The built-in fact categories as (builtin_key, default name), in sort order. */
internal val BUILTIN_CATEGORIES = listOf("notes" to "Notes", "likes" to "Likes", "dislikes" to "Dislikes")

/** The built-in relationship labels as (builtin_key, default name), in sort order. */
internal val BUILTIN_LABELS = listOf("family" to "Family", "friend" to "Friend", "work" to "Work")

/** The built-in fact categories and relationship labels; fresh installs and upgrades seed alike. */
internal fun seedPeopleMemory(connection: SQLiteConnection) {
    BUILTIN_CATEGORIES.forEachIndexed { index, (key, name) ->
        connection.execSQL(
            "INSERT INTO detail_categories (name, builtin_key, sort_order, hidden) VALUES ('$name', '$key', $index, 0)",
        )
    }
    BUILTIN_LABELS.forEachIndexed { index, (key, name) ->
        connection.execSQL(
            "INSERT INTO relationship_labels (name, builtin_key, sort_order) VALUES ('$name', '$key', $index)",
        )
    }
}

/**
 * Version 2 to 3: photos on entries (`entry_photos`). The statements are copied from
 * `schemas/.../3.json` with the table name filled in.
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        V3_STATEMENTS.forEach { connection.execSQL(it) }
    }
}

private val V3_STATEMENTS = listOf(
    "CREATE TABLE IF NOT EXISTS `entry_photos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `entry_id` INTEGER NOT NULL, `file_name` TEXT NOT NULL, `position` INTEGER NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, FOREIGN KEY(`entry_id`) REFERENCES `entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_entry_photos_entry_id` ON `entry_photos` (`entry_id`)",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_entry_photos_file_name` ON `entry_photos` (`file_name`)",
)
