package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.lattice.core.data.db.entities.DetailCategoryEntity
import com.lattice.core.data.db.entities.EntryContactEntity
import com.lattice.core.data.db.entities.EntryContextEntity
import com.lattice.core.data.db.entities.EntryEntity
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
import com.lattice.core.data.db.entities.StayInTouchEntity
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.db.entities.TrackerEventEntity

/**
 * Whole-table reads, deletes and id-preserving inserts for export and import. Call it only inside
 * one transaction (BackupRepository does). Inserts abort on any conflict: a bad row must fail the
 * import, never be skipped or replace another.
 */
@Dao
interface BackupDao {
    // --- Reads, each in primary-key order so a snapshot is deterministic ---

    @Query("SELECT * FROM entries ORDER BY id")
    suspend fun entries(): List<EntryEntity>

    @Query("SELECT * FROM trackers ORDER BY id")
    suspend fun trackers(): List<TrackerEntity>

    @Query("SELECT * FROM tracker_events ORDER BY id")
    suspend fun trackerEvents(): List<TrackerEventEntity>

    @Query("SELECT * FROM people ORDER BY id")
    suspend fun people(): List<PersonEntity>

    @Query("SELECT * FROM person_handles ORDER BY handle")
    suspend fun personHandles(): List<PersonHandleEntity>

    @Query("SELECT * FROM entry_contacts ORDER BY entry_id, person_id")
    suspend fun contacts(): List<EntryContactEntity>

    @Query("SELECT * FROM entry_mentions ORDER BY entry_id, person_id")
    suspend fun mentions(): List<EntryMentionEntity>

    @Query("SELECT * FROM entry_contexts ORDER BY entry_id, kind, value")
    suspend fun contexts(): List<EntryContextEntity>

    @Query("SELECT * FROM detail_categories ORDER BY id")
    suspend fun detailCategories(): List<DetailCategoryEntity>

    @Query("SELECT * FROM person_details ORDER BY id")
    suspend fun details(): List<PersonDetailEntity>

    @Query("SELECT * FROM person_dates ORDER BY id")
    suspend fun dates(): List<PersonDateEntity>

    @Query("SELECT * FROM gifts ORDER BY id")
    suspend fun gifts(): List<GiftEntity>

    @Query("SELECT * FROM relationship_labels ORDER BY id")
    suspend fun relationshipLabels(): List<RelationshipLabelEntity>

    @Query("SELECT * FROM person_labels ORDER BY person_id, label_id")
    suspend fun personLabels(): List<PersonLabelEntity>

    @Query("SELECT * FROM person_links ORDER BY id")
    suspend fun personLinks(): List<PersonLinkEntity>

    @Query("SELECT * FROM stay_in_touch ORDER BY person_id")
    suspend fun stayInTouch(): List<StayInTouchEntity>

    @Query("SELECT * FROM entry_photos ORDER BY id")
    suspend fun photos(): List<EntryPhotoEntity>

    @Query("SELECT * FROM person_photos ORDER BY person_id")
    suspend fun personPhotos(): List<PersonPhotoEntity>

    @Query("SELECT * FROM ignored_names ORDER BY `key`")
    suspend fun ignoredNames(): List<IgnoredNameEntity>

    // --- Built-ins missing after an import ---

    @Query("SELECT builtin_key FROM detail_categories WHERE builtin_key IS NOT NULL")
    suspend fun categoryBuiltinKeys(): List<String>

    @Query("SELECT COALESCE(MAX(sort_order) + 1, 0) FROM detail_categories")
    suspend fun nextCategorySortOrder(): Int

    @Query("SELECT builtin_key FROM relationship_labels WHERE builtin_key IS NOT NULL")
    suspend fun labelBuiltinKeys(): List<String>

    @Query("SELECT COALESCE(MAX(sort_order) + 1, 0) FROM relationship_labels")
    suspend fun nextLabelSortOrder(): Int

    // --- Deletes (children first; see BackupRepository.replaceAll) ---

    @Query("DELETE FROM entry_photos")
    suspend fun deletePhotos()

    @Query("DELETE FROM person_photos")
    suspend fun deletePersonPhotos()

    /** Made from the entries again, so not in a backup. */
    @Query("DELETE FROM entry_meanings")
    suspend fun deleteMeanings()

    @Query("DELETE FROM ignored_names")
    suspend fun deleteIgnoredNames()

    @Query("DELETE FROM snoozes")
    suspend fun deleteSnoozes()

    @Query("DELETE FROM stay_in_touch")
    suspend fun deleteStayInTouch()

    @Query("DELETE FROM person_links")
    suspend fun deletePersonLinks()

    @Query("DELETE FROM person_labels")
    suspend fun deletePersonLabels()

    @Query("DELETE FROM gifts")
    suspend fun deleteGifts()

    @Query("DELETE FROM person_dates")
    suspend fun deleteDates()

    @Query("DELETE FROM person_details")
    suspend fun deleteDetails()

    @Query("DELETE FROM relationship_labels")
    suspend fun deleteRelationshipLabels()

    @Query("DELETE FROM detail_categories")
    suspend fun deleteDetailCategories()

    @Query("DELETE FROM entry_contexts")
    suspend fun deleteContexts()

    @Query("DELETE FROM entry_mentions")
    suspend fun deleteMentions()

    @Query("DELETE FROM entry_contacts")
    suspend fun deleteContacts()

    @Query("DELETE FROM person_handles")
    suspend fun deletePersonHandles()

    @Query("DELETE FROM tracker_events")
    suspend fun deleteTrackerEvents()

    @Query("DELETE FROM people")
    suspend fun deletePeople()

    @Query("DELETE FROM trackers")
    suspend fun deleteTrackers()

    @Query("DELETE FROM entries")
    suspend fun deleteEntries()

    /**
     * Forgets every AUTOINCREMENT counter. Called by `replaceAll` after its deletes, when every
     * counted table is empty: the inserts then set each counter from the imported ids, so an earlier
     * import's huge id cannot outlive a clean restore (code scanning alert #2).
     */
    @Query("DELETE FROM sqlite_sequence")
    suspend fun resetIdCounters()

    // --- Inserts with the given ids (parents first) ---

    @Insert suspend fun insertEntries(rows: List<EntryEntity>)

    @Insert suspend fun insertPhotos(rows: List<EntryPhotoEntity>)

    @Insert suspend fun insertTrackers(rows: List<TrackerEntity>)

    @Insert suspend fun insertTrackerEvents(rows: List<TrackerEventEntity>)

    @Insert suspend fun insertPeople(rows: List<PersonEntity>)

    @Insert suspend fun insertPersonPhotos(rows: List<PersonPhotoEntity>)

    @Insert suspend fun insertPersonHandles(rows: List<PersonHandleEntity>)

    @Insert suspend fun insertContacts(rows: List<EntryContactEntity>)

    @Insert suspend fun insertMentions(rows: List<EntryMentionEntity>)

    @Insert suspend fun insertContexts(rows: List<EntryContextEntity>)

    @Insert suspend fun insertDetailCategories(rows: List<DetailCategoryEntity>)

    @Insert suspend fun insertRelationshipLabels(rows: List<RelationshipLabelEntity>)

    @Insert suspend fun insertDetails(rows: List<PersonDetailEntity>)

    @Insert suspend fun insertDates(rows: List<PersonDateEntity>)

    @Insert suspend fun insertGifts(rows: List<GiftEntity>)

    @Insert suspend fun insertPersonLabels(rows: List<PersonLabelEntity>)

    @Insert suspend fun insertPersonLinks(rows: List<PersonLinkEntity>)

    @Insert suspend fun insertIgnoredNames(rows: List<IgnoredNameEntity>)

    @Insert suspend fun insertStayInTouch(rows: List<StayInTouchEntity>)
}
