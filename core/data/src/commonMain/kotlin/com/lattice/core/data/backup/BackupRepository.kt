package com.lattice.core.data.backup

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.repository.dataCall
import com.lattice.core.data.repository.readTransaction
import com.lattice.core.data.repository.writeTransaction
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult

/** Export ([snapshot]) and import ([replaceAll]) of the whole database. */
class BackupRepository(private val db: LatticeDatabase, private val clock: AppClock) {
    private val dao = db.backupDao()

    /**
     * Every row of every table, read in one read transaction so the export is consistent, stamped
     * with [AppClock.now]. Rows are in primary-key order.
     */
    suspend fun snapshot(): BackupDocument = db.readTransaction {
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
        )
    }

    /**
     * Replaces the whole database with [doc] in ONE write transaction: deletes every row (children
     * first), then inserts the file's rows (parents first) with their ids. Foreign keys stay on,
     * so any bad reference, duplicate key or taken tag aborts the transaction and leaves the
     * database exactly as it was ([DataResult.Error]). The seed trackers are replaced by the
     * file's trackers, not re-seeded.
     *
     * Ids: the tables use AUTOINCREMENT. Inserting an explicit id raises `sqlite_sequence` to at
     * least that id, and the deletes never lower it, so later inserts get ids past every imported
     * one.
     */
    suspend fun replaceAll(doc: BackupDocument): DataResult<Unit> = dataCall {
        db.writeTransaction {
            dao.deleteContexts()
            dao.deleteMentions()
            dao.deleteContacts()
            dao.deletePersonHandles()
            dao.deleteTrackerEvents()
            dao.deletePeople()
            dao.deleteTrackers()
            dao.deleteEntries()

            dao.insertEntries(doc.entries.map { it.toEntity() })
            dao.insertTrackers(doc.trackers.map { it.toEntity() })
            dao.insertTrackerEvents(doc.trackerEvents.map { it.toEntity() })
            dao.insertPeople(doc.people.map { it.toEntity() })
            dao.insertPersonHandles(doc.personHandles.map { it.toEntity() })
            dao.insertContacts(doc.contacts.map { it.toEntity() })
            dao.insertMentions(doc.mentions.map { it.toEntity() })
            dao.insertContexts(doc.contexts.map { it.toEntity() })
        }
    }
}
