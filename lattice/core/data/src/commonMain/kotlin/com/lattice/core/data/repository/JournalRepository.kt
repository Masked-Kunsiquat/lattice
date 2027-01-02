package com.lattice.core.data.repository

import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.dao.TappedTrackerRow
import com.lattice.core.data.db.entities.EntryContactEntity
import com.lattice.core.data.db.entities.EntryContextEntity
import com.lattice.core.data.db.entities.EntryEntity
import com.lattice.core.data.db.entities.EntryMentionEntity
import com.lattice.core.data.db.entities.EntryPhotoEntity
import com.lattice.core.data.db.entities.EntryWithRelations
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.TrackerEventEntity
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PersonRef
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.model.TrackerDay
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.TrackerUse
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.tokens.TokenParser
import com.lattice.core.data.tokens.shownNickname
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.InputProblem
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import shared.base.result.DataResult

/**
 * The journal's entries. Every save runs in one transaction: write the entry row, delete the
 * text-derived rows (`source = text` tracker events, mentions, contexts), then re-parse the text and
 * insert them again. Tap events and contacts are written only from a draft's `taps` and `with`, and
 * are never touched by a re-parse. A mention never writes contact.
 *
 * `localDate` is computed once at write time from [AppClock.timeZone] and stored; it is never
 * recomputed on read, and an edit recomputes it only when `occurredAt` changes.
 */
@MustUseReturnValues
class JournalRepository(
    private val db: LatticeDatabase,
    private val clock: AppClock,
    private val photoStore: PhotoStore,
) {
    private val dao = db.journalDao()
    private val peopleDao = db.peopleDao()
    private val trackerDao = db.trackerDao()
    private val photoDao = db.photoDao()
    private val meaningDao = db.meaningDao()

    /**
     * Creates an entry (`id == null`) or rewrites an existing one from [draft], in one
     * transaction. What the draft leaves null is kept (see [EntryDraft]). `local_date` comes from the entry's time and moves
     * only if that does. Returns the entry's id, or [AppError.DatabaseError.NotFound] if [id] does not exist.
     */
    suspend fun saveEntry(id: Long?, draft: EntryDraft): DataResult<Long> = dataCall {
        val (savedId, orphans) = journalPhotoLock.withLock {
            db.writeTransaction {
                val nowMs = clock.now().toEpochMilliseconds()
                val entryId = if (id == null) insert(draft, nowMs) else id.also { rewrite(it, draft, nowMs) }
                rebuildTextRows(entryId, draft.text)
                replaceTaps(entryId, draft.taps)
                replaceContacts(entryId, draft.with)
                entryId to replacePhotos(entryId, draft.photos, nowMs)
            }
        }
        deleteFilesQuietly(orphans)
        savedId
    }

    /** Inserts [draft]'s row and returns its id. Inside a write transaction. */
    private suspend fun insert(draft: EntryDraft, nowMs: Long): Long {
        val occurredMs = draft.occurredAt?.toEpochMilliseconds() ?: nowMs
        return dao.insertEntry(
            EntryEntity(
                kind = EntryKind.ENTRY,
                occurredAt = occurredMs,
                localDate = localDateOf(Instant.fromEpochMilliseconds(occurredMs), clock.timeZone()).toString(),
                valence = draft.mood?.valence,
                energy = draft.mood?.energy,
                text = draft.text,
                createdAt = nowMs,
                updatedAt = nowMs,
            ),
        )
    }

    /** Rewrites the row of entry [id] from [draft]. Inside a write transaction. */
    private suspend fun rewrite(id: Long, draft: EntryDraft, nowMs: Long) {
        val existing = dao.getEntry(id) ?: throw AppError.DatabaseError.NotFound()
        val occurredMs = draft.occurredAt?.toEpochMilliseconds() ?: existing.occurredAt
        if (draft.text != existing.text) meaningDao.forget(id)
        dao.updateEntry(
            existing.copy(
                // A backup holding a "checkin" with no mood is refused, and an edit may clear the mood.
                kind = EntryKind.ENTRY,
                occurredAt = occurredMs,
                // The stored date never shifts unless the time itself was edited.
                localDate = if (occurredMs == existing.occurredAt) {
                    existing.localDate
                } else {
                    localDateOf(Instant.fromEpochMilliseconds(occurredMs), clock.timeZone()).toString()
                },
                valence = draft.mood?.valence,
                energy = draft.mood?.energy,
                text = draft.text,
                updatedAt = nowMs,
            ),
        )
    }

    /** Replaces [entryId]'s own taps (`source = tap`, never its text's events); null keeps them. Inside a write transaction. */
    private suspend fun replaceTaps(entryId: Long, taps: List<TrackerTap>?) {
        if (taps == null) return
        dao.deleteTapEvents(entryId)
        if (taps.isEmpty()) return
        dao.insertEvents(taps.map { TrackerEventEntity(entryId = entryId, trackerId = it.trackerId, value = it.value, source = EventSource.TAP) })
    }

    /** Replaces who [entryId] was "with", one row per person; null keeps them. Inside a write transaction. */
    private suspend fun replaceContacts(entryId: Long, with: List<WithPerson>?) {
        if (with == null) return
        dao.deleteContacts(entryId)
        if (with.isEmpty()) return
        dao.insertContacts(with.distinctBy { it.personId }.map { EntryContactEntity(entryId = entryId, personId = it.personId, mode = it.mode) })
    }

    /**
     * Says that [entryId] was "with" [with], from a tap on the saved entry (#421); everyone it already was with stays as
     * they are, this person included: then it is false, and nothing was written. [AppError.DatabaseError.NotFound] if the entry is gone.
     */
    suspend fun addContact(entryId: Long, with: WithPerson): DataResult<Boolean> = dataCall {
        db.writeTransaction {
            val entry = dao.getEntry(entryId) ?: throw AppError.DatabaseError.NotFound()
            val added = dao.insertContact(EntryContactEntity(entryId = entryId, personId = with.personId, mode = with.mode)) != -1L
            if (added) dao.updateEntry(entry.copy(updatedAt = clock.now().toEpochMilliseconds()))
            added
        }
    }

    /** Takes back what [addContact] wrote, unless the entry says something else about them by now: then it is false. */
    suspend fun removeContact(entryId: Long, with: WithPerson): DataResult<Boolean> = dataCall {
        db.writeTransaction {
            val entry = dao.getEntry(entryId) ?: throw AppError.DatabaseError.NotFound()
            val removed = dao.deleteContact(entryId, with.personId, with.mode) > 0
            if (removed) dao.updateEntry(entry.copy(updatedAt = clock.now().toEpochMilliseconds()))
            removed
        }
    }

    /** Deletes an entry and (by cascade) all its rows. [AppError.DatabaseError.NotFound] if absent. */
    suspend fun delete(id: Long): DataResult<Unit> = dataCall {
        val names = journalPhotoLock.withLock {
            db.writeTransaction {
                val names = photoDao.forEntry(id).map { it.fileName }
                if (dao.deleteEntry(id) == 0) throw AppError.DatabaseError.NotFound()
                names
            }
        }
        deleteFilesQuietly(names)
    }

    /** How many photo rows exist, entries' and people's. */
    suspend fun photoCount(): DataResult<Int> = dataCall { photoDao.count() }

    /** How many photos entries hold, people's left out. */
    suspend fun entryPhotoCount(): DataResult<Int> = dataCall { photoDao.entryPhotoCount() }

    /**
     * Replaces [entryId]'s photo rows with [refs] in order and returns the file names that are no
     * longer referenced by it. Null [refs] keeps the current rows (a text-only edit) and returns
     * nothing. Call it inside a write transaction; delete the files after commit.
     */
    private suspend fun replacePhotos(entryId: Long, refs: List<PhotoRef>?, nowMs: Long): List<String> {
        if (refs == null) return emptyList()
        val before = photoDao.forEntry(entryId).map { it.fileName }
        photoDao.deleteForEntry(entryId)
        if (refs.isNotEmpty()) {
            photoDao.insertAll(
                refs.mapIndexed { i, r ->
                    EntryPhotoEntity(entryId = entryId, fileName = r.fileName, position = i, width = r.width, height = r.height, addedAt = nowMs)
                },
            )
        }
        val kept = refs.mapTo(HashSet()) { it.fileName }
        return before.filter { it !in kept }
    }

    /**
     * Runs after a commit: a failing delete must not turn a saved change into an error. Deletes
     * only the files no row references NOW: another save that committed meanwhile may have taken
     * one of [names] (asked again just before deleting; a failed lookup deletes nothing).
     */
    internal suspend fun deleteFilesQuietly(names: List<String>) {
        if (names.isEmpty()) return
        try {
            // Lookup and delete under the photo lock: no save can add a row naming one of these
            // files between the two.
            journalPhotoLock.withLock {
                val referenced = photoDao.allFileNames().toHashSet()
                val unreferenced = names.filter { it !in referenced }
                if (unreferenced.isNotEmpty()) photoStore.delete(unreferenced)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The rows are committed; leftover files are swept as orphans later.
        }
    }

    /** Each tracker's events on [date], from every entry that day, by tracker id. */
    fun trackerDay(date: LocalDate): Flow<Map<Long, TrackerDay>> = dao.eventsOnDate(date.toString()).map { rows ->
        rows.groupBy { it.trackerId }.mapValues { (_, events) ->
            TrackerDay(
                events = events.size,
                total = events.sumOf { it.value ?: 1.0 },
                last = events.lastOrNull { it.value != null }?.value,
            )
        }
    }

    /**
     * The newest entry created at or after [since] whose text has [textHash]
     * (`String.hashCode()`) and with [valence] and (when given) [occurredAt]; null if none. Tells
     * whether a save that started at [since] went through when the form that ran it was kept from
     * before it finished. A hash, because the submitted text may be too long to keep in that state.
     */
    suspend fun findSaved(since: Instant, textHash: Int, valence: Double?, occurredAt: Instant?): DataResult<Long?> = dataCall {
        dao.createdSince(since.toEpochMilliseconds()).firstOrNull { e ->
            e.text.hashCode() == textHash && e.valence == valence &&
                (occurredAt == null || e.occurredAt == occurredAt.toEpochMilliseconds())
        }?.id
    }

    /**
     * The save moment's line for entry [id] ([MomentLine]), read in one transaction; null if the
     * entry is gone. Dates are the entries' own `local_date`, so a backdated entry gets its own week.
     */
    suspend fun momentLine(id: Long): DataResult<MomentLine?> = dataCall {
        db.readTransaction {
            val entry = dao.getEntry(id) ?: return@readTransaction null
            val date = LocalDate.parse(entry.localDate)
            val previous = dao.previousDate(id, entry.localDate)?.let(LocalDate::parse)
            val gap = previous?.daysUntil(date) ?: 0
            if (gap >= MIN_GAP_DAYS) return@readTransaction MomentLine.WelcomeBack(gap)
            val run = dao.tappedTrackers(id)
                .map { it to runLength(dao.trackerDates(it.id, entry.localDate), date) }
                .filter { it.second >= MIN_RUN_DAYS }
                .sortedWith(compareByDescending<Pair<TappedTrackerRow, Int>> { it.second }.thenBy { it.first.boardOrder })
                .firstOrNull()
            if (run != null) return@readTransaction MomentLine.Running(run.first.emoji, run.first.label, run.second)
            val monday = date.minus(DatePeriod(days = date.dayOfWeek.isoDayNumber - 1))
            MomentLine.ThisWeek(dao.countBetween(monday.toString(), entry.localDate))
        }
    }

    /** Each handle, lowercase as stored, to its person's name: aliases and archived people too (#129). */
    fun handleNames(): Flow<Map<String, String>> = dao.handleNames().map { rows ->
        rows.associate { it.handle to (it.nickname?.let { name -> shownNickname(name, it.handle) } ?: it.name) }
    }

    /** As [handleNames], but a nickname is its person's name too: for a reader who doesn't know who "Mom" is. */
    fun fullNames(): Flow<Map<String, String>> = dao.handleNames().map { rows -> rows.associate { it.handle to it.name } }

    /** Each handle to every name search finds its person by: the full name and all nicknames. */
    fun searchNames(): Flow<Map<String, List<String>>> = dao.handleNames().map { rows ->
        val named = rows.groupBy { it.personId }.mapValues { (_, own) -> (own.map { it.name } + own.mapNotNull { it.nickname }).distinct() }
        rows.associate { it.handle to named.getValue(it.personId) }
    }

    /** Each handle, as [handleNames], to its person's id. */
    fun handlePeople(): Flow<Map<String, Long>> = dao.handleNames().map { rows -> rows.associate { it.handle to it.personId } }

    /** Person id to the mode written with that contact (null when none was given); only people "with" the entry are keys. */
    fun contactModes(entryId: Long): Flow<Map<Long, ContactMode?>> =
        dao.contactModes(entryId).map { rows -> rows.associate { it.personId to it.mode } }

    /** Every entry, newest first. */
    fun timeline(): Flow<List<TimelineItem>> = dao.timeline().map { rows -> rows.map(::toTimelineItem) }

    fun item(id: Long): Flow<TimelineItem?> = dao.item(id).map { row -> row?.let(::toTimelineItem) }

    /** The `@handles` in [text] that no person holds (lowercase). */
    suspend fun unknownHandles(text: String): DataResult<Set<String>> = dataCall {
        val handles = TokenParser.parse(text).people
        if (handles.isEmpty()) return@dataCall emptySet()
        val known = peopleDao.getHandles(handles.toList()).mapTo(HashSet()) { it.handle }
        handles.filterTo(LinkedHashSet()) { it !in known }
    }

    /**
     * Deletes and re-inserts [entryId]'s text-derived rows from [text]. Never touches tap events or
     * contacts. Call it inside a write transaction.
     */
    internal suspend fun rebuildTextRows(entryId: Long, text: String) {
        dao.deleteTextEvents(entryId)
        dao.deleteMentions(entryId)
        dao.deleteContexts(entryId)
        val parsed = TokenParser.parse(text)
        if (parsed.trackers.isNotEmpty()) {
            val ids = ensureTrackerTags(
                trackerDao,
                parsed.trackers.map { it.tag },
                parsed.trackers.filter { it.value != null }.mapTo(HashSet()) { it.tag },
            )
            dao.insertEvents(
                parsed.trackers.map {
                    TrackerEventEntity(entryId = entryId, trackerId = ids.getValue(it.tag), value = it.value, source = EventSource.TEXT)
                },
            )
        }
        linkMentions(entryId, parsed.people)
        val contexts = parsed.contexts.map { EntryContextEntity(entryId, ContextKind.CONTEXT, it) } +
            parsed.places.map { EntryContextEntity(entryId, ContextKind.PLACE, it) }
        if (contexts.isNotEmpty()) dao.insertContexts(contexts)
    }

    /**
     * Inserts a mention row for each of [handles] that resolves to a person; unknown handles are
     * skipped (they stay in the text). Existing rows are kept. Writes only `entry_mentions`.
     * Call it inside a write transaction.
     */
    internal suspend fun linkMentions(entryId: Long, handles: Set<String>) {
        if (handles.isEmpty()) return
        val personIds = peopleDao.getHandles(handles.toList()).map { it.personId }.distinct()
        if (personIds.isNotEmpty()) dao.insertMentions(personIds.map { EntryMentionEntity(entryId, it) })
    }

    internal fun toTimelineItem(row: EntryWithRelations): TimelineItem = with(row) {
        TimelineItem(
            id = entry.id,
            occurredAt = Instant.fromEpochMilliseconds(entry.occurredAt),
            localDate = LocalDate.parse(entry.localDate),
            mood = entry.valence?.let { Mood(it, entry.energy) },
            text = entry.text,
            trackers = events.sortedBy { it.event.id }.map {
                TrackerUse(it.tracker.id, it.tracker.tag, it.tracker.emoji, it.event.value, it.event.source)
            },
            withPeople = withPeople.toRefs(),
            mentioned = mentioned.toRefs(),
            photos = photos.sortedBy { it.position }.map { PhotoRef(it.fileName, it.width, it.height) },
        )
    }

    private fun List<PersonEntity>.toRefs(): List<PersonRef> =
        sortedWith(compareBy({ it.displayName.lowercase() }, { it.id })).map { PersonRef(it.id, it.displayName) }

    private fun localDateOf(instant: Instant, zone: TimeZone): LocalDate = instant.toLocalDateTime(zone).date

    /**
     * Inserts an imported check-in with its own time and stored date, its TAP events, its text rows
     * and its photo rows (in order). Writes no contact. Call it inside a write transaction under
     * [journalPhotoLock].
     */
    internal suspend fun insertImportedCheckIn(
        occurredAtMs: Long,
        localDate: LocalDate,
        mood: Mood,
        note: String,
        taps: List<TrackerTap>,
        photos: List<PhotoRef>,
        nowMs: Long,
    ): Long {
        val id = dao.insertEntry(
            EntryEntity(
                kind = EntryKind.ENTRY,
                occurredAt = occurredAtMs,
                localDate = localDate.toString(),
                valence = mood.valence,
                energy = mood.energy,
                text = note,
                createdAt = nowMs,
                updatedAt = nowMs,
            ),
        )
        if (taps.isNotEmpty()) {
            dao.insertEvents(taps.map { TrackerEventEntity(entryId = id, trackerId = it.trackerId, value = it.value, source = EventSource.TAP) })
        }
        rebuildTextRows(id, note)
        // A new entry had no photos, so none are left to delete.
        val _ = replacePhotos(id, photos, nowMs)
        return id
    }

    /** How many entries occurred at any of [epochMs] (chunked under SQLite's variable limit). */
    internal suspend fun countOccurredAt(epochMs: Collection<Long>): Int =
        epochMs.distinct().chunked(500).sumOf { dao.countAt(it) }
}

/**
 * One per process: every photo-row write (each save and delete transaction, and an import's
 * transaction) and every post-commit lookup-and-delete of photo files runs under it, so a file is
 * never deleted after a lookup that missed a row committed in between.
 */
internal val journalPhotoLock = Mutex()

/** Consecutive days in [datesDesc] (newest first) ending on [end]; 0 if [end] is not among them. */
private fun runLength(datesDesc: List<String>, end: LocalDate): Int {
    var expected = end
    var n = 0
    for (d in datesDesc.map(LocalDate::parse)) {
        if (d != expected) break
        n++
        expected = expected.minus(DatePeriod(days = 1))
    }
    return n
}
