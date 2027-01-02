package com.lattice.core.data.backup

import com.lattice.core.data.db.BUILTIN_CATEGORIES
import com.lattice.core.data.db.BUILTIN_LABELS
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.entities.DetailCategoryEntity
import com.lattice.core.data.db.entities.RelationshipLabelEntity
import com.lattice.core.data.repository.dataCall
import com.lattice.core.data.repository.readTransaction
import com.lattice.core.data.repository.writeTransaction
import com.lattice.core.data.time.AppClock
import shared.base.result.DataResult

/** Export ([snapshot]) and import ([replaceAll]) of the whole database. */
@MustUseReturnValues
class BackupRepository(private val db: LatticeDatabase, private val clock: AppClock) : BackupRows {
    private val dao = db.backupDao()

    /**
     * Every row of every table, read in one read transaction so the export is consistent, stamped
     * with [AppClock.now]. Rows are in primary-key order.
     */
    override suspend fun snapshot(): BackupDocument = db.readTransaction {
        BackupDocument(
            exportedAt = clock.now(),
            entries = dao.entries().map { it.toRow() },
            trackers = dao.trackers().map { it.toRow() },
            trackerEvents = dao.trackerEvents().map { it.toRow() },
            people = dao.people().map { it.toRow() },
            personHandles = dao.personHandles().map { it.toRow() },
            contacts = dao.contacts().map { it.toRow() },
            mentions = dao.mentions().map { it.toRow() },
            contexts = dao.contexts().map { it.toRow() },
            detailCategories = dao.detailCategories().map { it.toRow() },
            details = dao.details().map { it.toRow() },
            dates = dao.dates().map { it.toRow() },
            gifts = dao.gifts().map { it.toRow() },
            relationshipLabels = dao.relationshipLabels().map { it.toRow() },
            personLabels = dao.personLabels().map { it.toRow() },
            personLinks = dao.personLinks().map { it.toRow() },
            stayInTouch = dao.stayInTouch().map { it.toRow() },
            photos = dao.photos().map { it.toRow() },
            personPhotos = dao.personPhotos().map { it.toRow() },
            ignoredNames = dao.ignoredNames().map { it.toRow() },
        )
    }

    /**
     * Replaces the whole database with [doc] in ONE write transaction: deletes every row (children
     * first), then inserts the file's rows (parents first) with their ids. Foreign keys stay on,
     * so any bad reference, duplicate key or taken tag aborts the transaction and leaves the
     * database exactly as it was ([DataResult.Error]). The seed trackers are replaced by the
     * file's trackers, not re-seeded.
     *
     * Ids: the tables use AUTOINCREMENT. After the deletes every counter is forgotten
     * (`sqlite_sequence`; deletes alone never lower it), and inserting an explicit id raises its
     * table's counter to at least that id, so later inserts get ids past every imported one and an
     * earlier import's ids leave nothing behind.
     */
    override suspend fun replaceAll(doc: BackupDocument): DataResult<Unit> = dataCall {
        db.writeTransaction {
            dao.deletePhotos()
            dao.deletePersonPhotos()
            dao.deleteIgnoredNames()
            dao.deleteMeanings()
            dao.deleteSnoozes() // keyed by ids that are about to be replaced; not exported
            dao.deleteStayInTouch()
            dao.deletePersonLinks()
            dao.deletePersonLabels()
            dao.deleteGifts()
            dao.deleteDates()
            dao.deleteDetails()
            dao.deleteContexts()
            dao.deleteMentions()
            dao.deleteContacts()
            dao.deletePersonHandles()
            dao.deleteTrackerEvents()
            dao.deletePeople()
            dao.deleteTrackers()
            dao.deleteRelationshipLabels()
            dao.deleteDetailCategories()
            dao.deleteEntries()
            dao.resetIdCounters()

            dao.insertEntries(doc.entries.map { it.toEntity() })
            dao.insertPhotos(doc.photos.map { it.toEntity() })
            dao.insertTrackers(doc.trackers.map { it.toEntity() })
            dao.insertTrackerEvents(doc.trackerEvents.map { it.toEntity() })
            dao.insertPeople(doc.people.map { it.toEntity() })
            dao.insertPersonPhotos(doc.personPhotos.map { it.toEntity() })
            dao.insertPersonHandles(doc.personHandles.map { it.toEntity() })
            dao.insertContacts(doc.contacts.map { it.toEntity() })
            dao.insertMentions(doc.mentions.map { it.toEntity() })
            dao.insertContexts(doc.contexts.map { it.toEntity() })
            dao.insertDetailCategories(doc.detailCategories.map { it.toEntity() })
            dao.insertRelationshipLabels(doc.relationshipLabels.map { it.toEntity() })
            dao.insertDetails(doc.details.map { it.toEntity() })
            dao.insertDates(doc.dates.map { it.toEntity() })
            dao.insertGifts(doc.gifts.map { it.toEntity() })
            dao.insertPersonLabels(doc.personLabels.map { it.toEntity() })
            dao.insertPersonLinks(doc.personLinks.map { it.toEntity() })
            dao.insertStayInTouch(doc.stayInTouch.map { it.toEntity() })
            dao.insertIgnoredNames(doc.ignoredNames.map { it.toEntity() })
            restoreMissingBuiltIns()
        }
    }

    /** Every photo file name any row holds, entries' and people's: the rows' side of the import swap's recovery check. */
    override suspend fun photoFileNames(): Set<String> = db.photoDao().allFileNames().toSet()

    /** A file may lack a built-in (one edited by hand): put it back after the others. */
    private suspend fun restoreMissingBuiltIns() {
        val haveCategories = dao.categoryBuiltinKeys().toSet()
        var order = dao.nextCategorySortOrder()
        val missingCategories = BUILTIN_CATEGORIES.filter { it.first !in haveCategories }
            .map { (key, name) -> DetailCategoryEntity(name = name, builtinKey = key, sortOrder = order++) }
        if (missingCategories.isNotEmpty()) dao.insertDetailCategories(missingCategories)

        val haveLabels = dao.labelBuiltinKeys().toSet()
        var labelOrder = dao.nextLabelSortOrder()
        val missingLabels = BUILTIN_LABELS.filter { it.first !in haveLabels }
            .map { (key, name) -> RelationshipLabelEntity(name = name, builtinKey = key, sortOrder = labelOrder++) }
        if (missingLabels.isNotEmpty()) dao.insertRelationshipLabels(missingLabels)
    }
}
