package com.lattice.core.data.db

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.lattice.core.data.db.dao.BackupDao
import com.lattice.core.data.db.dao.JournalDao
import com.lattice.core.data.db.dao.PeopleDao
import com.lattice.core.data.db.dao.TrackerDao
import com.lattice.core.data.db.entities.EntryContactEntity
import com.lattice.core.data.db.entities.EntryContextEntity
import com.lattice.core.data.db.entities.EntryEntity
import com.lattice.core.data.db.entities.EntryMentionEntity
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.PersonHandleEntity
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.db.entities.TrackerEventEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

/** Database file name on every platform. */
const val LATTICE_DATABASE_NAME = "lattice.db"

/** Version 1 is the baseline; every schema change from here on needs a real migration. */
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
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
@ConstructedBy(LatticeDatabaseConstructor::class)
abstract class LatticeDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao
    abstract fun peopleDao(): PeopleDao
    abstract fun trackerDao(): TrackerDao
    abstract fun backupDao(): BackupDao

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
 * every open, and the tracker seed on create. It does NOT set a driver; each platform's builder
 * does (bundled on JVM and iOS, SQLCipher on Android).
 */
fun RoomDatabase.Builder<LatticeDatabase>.configureLatticeDatabase(): RoomDatabase.Builder<LatticeDatabase> =
    setQueryCoroutineContext(Dispatchers.IO)
        .addCallback(object : RoomDatabase.Callback() {
            override fun onCreate(connection: SQLiteConnection) {
                seedTrackers(connection)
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
