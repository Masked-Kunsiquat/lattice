package com.lattice.core.data.repository

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.PersonHandleEntity
import com.lattice.core.data.model.PersonPage
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.tokens.TokenParser
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate

/**
 * People and their handles. A handle is lowercase letters, digits and `_` (what the token parser
 * can match) and belongs to one person; a rename keeps the old handle as a non-primary alias.
 * Creating or renaming links every earlier entry that mentions the new handle. `lastWith` comes
 * only from `entry_contacts`.
 */
@MustUseReturnValues
class PeopleRepository(
    private val db: LatticeDatabase,
    private val journal: JournalRepository,
    private val clock: AppClock,
) {
    private val dao = db.peopleDao()
    private val journalDao = db.journalDao()

    /** Everyone, archived included: by `lastWith` descending (never-contacted last), then by name. A [labelId] keeps only people holding that label. */
    fun people(labelId: Long? = null): Flow<List<PersonSummary>> = dao.summaries(labelId).map { rows ->
        rows.map { PersonSummary(it.id, it.displayName, it.handle, it.lastWith?.let(LocalDate::parse), it.archived) }
    }

    /** Creates a person with [handle] as the primary handle. Returns the new id. */
    suspend fun create(displayName: String, handle: String): DataResult<Long> = dataCall {
        val name = validName(displayName)
        val h = validHandle(handle)
        db.writeTransaction {
            if (dao.getHandle(h) != null) throw handleTaken(h)
            val id = dao.insertPerson(PersonEntity(displayName = name, createdAt = clock.now().toEpochMilliseconds()))
            dao.insertHandle(PersonHandleEntity(handle = h, personId = id, isPrimary = true))
            relinkMentions(h)
            id
        }
    }

    /**
     * Renames the person and makes [newHandle] primary. The previous handles stay as aliases, so
     * old mentions keep resolving. Rejects a handle another person holds (primary or alias).
     */
    suspend fun rename(id: Long, displayName: String, newHandle: String): DataResult<Unit> = dataCall {
        val name = validName(displayName)
        val h = validHandle(newHandle)
        db.writeTransaction {
            val person = dao.getPerson(id) ?: throw AppError.DatabaseError.NotFound()
            val holder = dao.getHandle(h)
            if (holder != null && holder.personId != id) throw handleTaken(h)
            dao.updatePerson(person.copy(displayName = name))
            dao.clearPrimary(id)
            val row = PersonHandleEntity(handle = h, personId = id, isPrimary = true)
            // REPLACE only rewrites this person's own alias row; a new handle is a plain insert.
            if (holder == null) dao.insertHandle(row) else dao.replaceOwnHandle(row)
            relinkMentions(h)
        }
    }

    suspend fun setArchived(id: Long, archived: Boolean): DataResult<Unit> = dataCall {
        if (dao.setArchived(id, archived) == 0) throw AppError.DatabaseError.NotFound()
    }

    /**
     * Deletes the person, their handles, contacts, mention rows and photo (row and file). Entry
     * text is untouched, so their `@handle` stays in it as an unknown handle.
     */
    suspend fun delete(id: Long): DataResult<Unit> = dataCall {
        // The photo's name is read in the same locked transaction as the delete; its file goes
        // after the commit, and only if no row names it by then.
        val names = journalPhotoLock.withLock {
            db.writeTransaction {
                val names = listOfNotNull(db.photoDao().personPhoto(id)?.fileName)
                if (dao.deletePerson(id) == 0) throw AppError.DatabaseError.NotFound()
                names
            }
        }
        journal.deleteFilesQuietly(names)
    }

    /** The person's page, or null once they are deleted. */
    fun page(id: Long): Flow<PersonPage?> = combine(
        dao.personWithHandles(id),
        journalDao.withHistory(id),
        journalDao.mentionedIn(id),
    ) { person, withRows, mentionedRows ->
        if (person == null) return@combine null
        val withHistory = withRows.map(journal::toTimelineItem)
        PersonPage(
            person = person.person,
            handles = person.handles.sortedWith(compareBy({ !it.isPrimary }, { it.handle })),
            withHistory = withHistory,
            mentionedIn = mentionedRows.map(journal::toTimelineItem),
            lastWith = withHistory.maxOfOrNull { it.localDate },
        )
    }

    /**
     * Links every entry whose text mentions `@handle`. LIKE is a case-insensitive prefilter (ASCII
     * only, so a non-ASCII handle scans every entry with an `@`); each candidate is re-parsed and
     * only handles that resolve get a mention row. Never touches contacts. Call it inside a write
     * transaction.
     */
    private suspend fun relinkMentions(handle: String) {
        val pattern = if (handle.all { it.code < 128 }) "%@" + escapeLike(handle) + "%" else "%@%"
        for (entry in journalDao.entriesWithTextLike(pattern)) {
            if (handle in TokenParser.parse(entry.text).people) journal.linkMentions(entry.id, setOf(handle))
        }
    }

    private fun escapeLike(s: String): String =
        s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun validName(displayName: String): String {
        val name = displayName.trim()
        if (name.isEmpty()) throw AppError.ValidationError.Refused(InputProblem.NAME_BLANK)
        return name
    }

    /** Trims, drops one leading `@` and lowercases; the rest must be letters, digits or `_`. */
    private fun validHandle(handle: String): String {
        val h = handle.trim().removePrefix("@").lowercase()
        if (h.isEmpty()) throw AppError.ValidationError.Refused(InputProblem.HANDLE_BLANK)
        if (!isTokenName(h)) {
            throw AppError.ValidationError.Refused(InputProblem.HANDLE_INVALID)
        }
        return h
    }

    private fun handleTaken(h: String) = AppError.ValidationError.HandleTaken(h)
}
