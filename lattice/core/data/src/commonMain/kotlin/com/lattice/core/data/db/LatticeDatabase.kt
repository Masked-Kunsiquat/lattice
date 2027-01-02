package com.lattice.core.data.db

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.lattice.core.data.db.dao.BackupDao
import com.lattice.core.data.db.dao.InsightsDao
import com.lattice.core.data.db.dao.JournalDao
import com.lattice.core.data.db.dao.MeaningDao
import com.lattice.core.data.db.dao.MemoryDao
import com.lattice.core.data.db.dao.PeopleDao
import com.lattice.core.data.db.dao.PhotoDao
import com.lattice.core.data.db.dao.RelationshipDao
import com.lattice.core.data.db.dao.ReminderDao
import com.lattice.core.data.db.dao.SearchDao
import com.lattice.core.data.db.dao.TrackerDao
import com.lattice.core.data.db.entities.DetailCategoryEntity
import com.lattice.core.data.db.entities.EntryContactEntity
import com.lattice.core.data.db.entities.EntryContextEntity
import com.lattice.core.data.db.entities.EntryEntity
import com.lattice.core.data.db.entities.EntryFtsEntity
import com.lattice.core.data.db.entities.EntryMeaningEntity
import com.lattice.core.data.db.entities.EntryMentionEntity
import com.lattice.core.data.db.entities.EntryPhotoEntity
import com.lattice.core.data.db.entities.GiftEntity
import com.lattice.core.data.db.entities.IgnoredNameEntity
import com.lattice.core.data.db.entities.PersonDateEntity
import com.lattice.core.data.db.entities.PersonDetailEntity
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.PersonHandleEntity
import com.lattice.core.data.db.entities.PersonLabelEntity
import com.lattice.core.data.db.entities.PersonLinkEntity
import com.lattice.core.data.db.entities.PersonPhotoEntity
import com.lattice.core.data.db.entities.RelationshipLabelEntity
import com.lattice.core.data.db.entities.SnoozeEntity
import com.lattice.core.data.db.entities.StayInTouchEntity
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.db.entities.TrackerEventEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

/** Database file name on every platform. */
const val LATTICE_DATABASE_NAME = "lattice.db"

/**
 * Version 1 is the baseline (flattened before release); every later schema change needs a real
 * migration and a new committed schema file. 2 adds the search index ([MIGRATION_1_2]); 3 adds
 * `person_photos` ([MIGRATION_2_3]); 4 adds `person_handles.nickname` ([MIGRATION_3_4]);
 * 5 adds `ignored_names` ([MIGRATION_4_5]); 6 adds `entry_meanings` ([MIGRATION_5_6]).
 */
@Database(
    entities = [
        EntryEntity::class,
        TrackerEntity::class,
        TrackerEventEntity::class,
        PersonEntity::class,
        PersonHandleEntity::class,
        EntryContactEntity::class,
        EntryMentionEntity::class,
        EntryContextEntity::class,
        DetailCategoryEntity::class,
        PersonDetailEntity::class,
        PersonDateEntity::class,
        GiftEntity::class,
        RelationshipLabelEntity::class,
        PersonLabelEntity::class,
        PersonLinkEntity::class,
        StayInTouchEntity::class,
        SnoozeEntity::class,
        EntryPhotoEntity::class,
        PersonPhotoEntity::class,
        IgnoredNameEntity::class,
        EntryMeaningEntity::class,
        EntryFtsEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
@TypeConverters(Converters::class)
@ConstructedBy(LatticeDatabaseConstructor::class)
abstract class LatticeDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao
    abstract fun peopleDao(): PeopleDao
    abstract fun trackerDao(): TrackerDao
    abstract fun backupDao(): BackupDao
    abstract fun memoryDao(): MemoryDao
    abstract fun relationshipDao(): RelationshipDao
    abstract fun reminderDao(): ReminderDao
    abstract fun photoDao(): PhotoDao
    abstract fun searchDao(): SearchDao
    abstract fun insightsDao(): InsightsDao
    abstract fun meaningDao(): MeaningDao

    /** Anchor for platform extensions such as Android's `getDatabase(context)`. */
    companion object
}

/** Room's generated constructor for [LatticeDatabase]; KSP writes the `actual` for each target. */
@Suppress("KotlinNoActualForExpect")
expect object LatticeDatabaseConstructor : RoomDatabaseConstructor<LatticeDatabase> {
    override fun initialize(): LatticeDatabase
}

/**
 * Applies the settings every platform shares: [Dispatchers.IO] for queries, foreign keys on at
 * every open, and the tracker and people-memory seeds on create. It does
 * NOT set a driver; each platform's builder does (bundled on JVM and iOS, SQLCipher on Android).
 */
fun RoomDatabase.Builder<LatticeDatabase>.configureLatticeDatabase(): RoomDatabase.Builder<LatticeDatabase> =
    setQueryCoroutineContext(Dispatchers.IO)
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
        .addCallback(object : RoomDatabase.Callback() {
            override fun onCreate(connection: SQLiteConnection) {
                seedTrackers(connection)
                seedPeopleMemory(connection)
            }

            override fun onOpen(connection: SQLiteConnection) {
                connection.execSQL("PRAGMA foreign_keys = ON")
            }
        })

private class SeedTracker(
    val tag: String,
    val label: String,
    val emoji: String,
    val kind: String,
    val unit: String? = null,
)

private val SEED_TRACKERS = listOf(
    SeedTracker("sleep", "Sleep", "😴", "value", "h"),
    SeedTracker("coffee", "Coffee", "☕", "count"),
    SeedTracker("alcohol", "Alcohol", "🍺", "count"),
    SeedTracker("exercise", "Exercise", "🏋️", "toggle"),
    SeedTracker("walk", "Walk", "🚶", "toggle"),
    SeedTracker("outside", "Outside", "🌳", "toggle"),
    SeedTracker("work", "Work", "💼", "toggle"),
    SeedTracker("reading", "Reading", "📖", "toggle"),
    SeedTracker("gaming", "Gaming", "🎮", "toggle"),
    SeedTracker("cooking", "Cooking", "🍳", "toggle"),
    SeedTracker("cleaning", "Cleaning", "🧹", "toggle"),
    SeedTracker("meds", "Meds", "💊", "toggle"),
)

private fun seedTrackers(connection: SQLiteConnection) {
    SEED_TRACKERS.forEachIndexed { index, t ->
        val unit = t.unit?.let { "'$it'" } ?: "NULL"
        connection.execSQL(
            "INSERT INTO trackers (tag, label, emoji, kind, unit, on_board, board_order, archived) " +
                "VALUES ('${t.tag}', '${t.label}', '${t.emoji}', '${t.kind}', $unit, 1, $index, 0)",
        )
    }
}

/** The built-in fact categories as (builtin_key, default name), in sort order. */
internal val BUILTIN_CATEGORIES = listOf("notes" to "Notes", "likes" to "Likes", "dislikes" to "Dislikes")

/** The built-in relationship labels as (builtin_key, default name), in sort order. */
internal val BUILTIN_LABELS = listOf("family" to "Family", "friend" to "Friend", "work" to "Work")

/** The built-in fact categories and relationship labels, seeded on create. */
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
