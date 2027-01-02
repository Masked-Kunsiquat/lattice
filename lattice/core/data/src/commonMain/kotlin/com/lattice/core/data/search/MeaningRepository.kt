package com.lattice.core.data.search

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.dataCall
import com.lattice.core.data.repository.readTransaction
import com.lattice.core.data.repository.writeTransaction
import com.lattice.core.data.tokens.renderTokens
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import shared.base.result.DataResult
import shared.meaning.MEANING_BYTES
import shared.meaning.SharedTextModel
import shared.meaning.TextModel
import shared.meaning.closeness
import shared.meaning.partsOf
import shared.meaning.toBytes

/** An entry close in meaning to what was typed. [part] is its closest part, in the text as it is shown (`renderTokens`). */
data class RelatedEntry(val item: TimelineItem, val part: IntRange)

/** How many of the [total] entries with a text are ready to be found by meaning. */
data class MeaningProgress(val ready: Int, val total: Int) {
    val isDone: Boolean get() = ready == total
}

/**
 * Finds entries by what they mean (#73), on the phone. Entries are read once in the background ([readNew]), and again when
 * their text or the name of somebody in it changes. Never logs a text, a question or a result.
 */
@MustUseReturnValues
class MeaningRepository(
    private val db: LatticeDatabase,
    private val journal: JournalRepository,
    private val model: SharedTextModel,
    private val computeContext: CoroutineContext = Dispatchers.Default,
) {
    private val dao = db.meaningDao()
    private val searchDao = db.searchDao()
    private val journalDao = db.journalDao()

    /** Another way to cut a text into parts is another version: the numbers are in the order of its parts. */
    private val version = "${model.id}/parts-1"

    private class State(val unread: Map<Long, Long>, val total: Int)

    /** Each entry with a text and the hash of it as shown, newest first. Keeps no text: this is watched for as long as the app runs. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun hashes(): Flow<Map<Long, Long>> = journal.handleNames().distinctUntilChanged().flatMapLatest { names ->
        journalDao.entryTexts().conflate().map { entries -> entries.associate { it.id to hashOf(renderTokens(it.text, names).text) } }
    }.distinctUntilChanged()

    private fun state(): Flow<State> = combine(hashes(), dao.read(version).distinctUntilChanged()) { hashes, rows ->
        val read = rows.associate { it.entryId to it.textHash }
        State(hashes.filter { (id, hash) -> read[id] != hash }, hashes.size)
    }.conflate().flowOn(computeContext)

    fun progress(): Flow<MeaningProgress> = state().map { MeaningProgress(it.total - it.unread.size, it.total) }.distinctUntilChanged()

    /** The texts that wait to be read, each as a number that says nothing about it: another one means there is something new to read. */
    fun waiting(): Flow<Set<Long>> = state().map { it.unread.values.toSet() }.distinctUntilChanged()

    /**
     * Reads every entry that isn't ready, the newest first, until none is left. What is read stays, also when this is stopped.
     * An entry that can't be read doesn't keep the others from it; the answer is then its error.
     */
    suspend fun readNew(): DataResult<Unit> = dataCall {
        var unread = state().first().unread
        if (unread.isEmpty()) return@dataCall
        val failed = HashMap<Long, Exception>()
        model.use { open ->
            while (unread.isNotEmpty()) {
                val names = journal.handleNames().first()
                for (ids in unread.keys.chunked(WRITE_TOGETHER)) {
                    val read = dao.texts(ids).mapNotNull { row ->
                        val text = renderTokens(row.text, names).text
                        val hash = hashOf(text)
                        try {
                            Read(row.id, row.text, hash, numbersOf(text, open))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failed[hash] = e
                            null
                        }
                    }
                    db.writeTransaction { read.forEach { dao.put(it.entryId, it.text, version, it.textHash, it.numbers) } }
                }
                // What was written or changed meanwhile.
                unread = state().first().unread.filterValues { it !in failed }
            }
        }
        failed.values.firstOrNull()?.let { throw it }
    }

    private class Read(val entryId: Long, val text: String, val textHash: Long, val numbers: ByteArray)

    private suspend fun numbersOf(text: String, model: TextModel): ByteArray {
        val parts = partsOf(text)
        val numbers = ByteArray(parts.size * MEANING_BYTES)
        parts.forEachIndexed { i, part -> toBytes(model.read(text.substring(part))).copyInto(numbers, i * MEANING_BYTES) }
        return numbers
    }

    /**
     * The entries closest in meaning to the filter's text, the closest first, out of those the rest of the filter lets through.
     * None of them has the typed words: [SearchRepository.search] finds those, and with [ENOUGH_WITH_WORDS] of them this finds
     * nothing. Entries that aren't ready yet are left out, and of entries with the same text only one is given.
     */
    suspend fun related(filter: SearchFilter): DataResult<List<RelatedEntry>> = dataCall {
        // Opening the model takes a while, and it may not work on this phone: not for nothing.
        if (searchTerms(filter.text).isEmpty() || !dao.isAnyReady(version)) return@dataCall emptyList()
        val candidates = candidates(filter)
        if (candidates.isEmpty()) return@dataCall emptyList()
        val question = model.use { it.read(filter.text.trim()) }
        val names = journal.handleNames().first()
        withContext(computeContext) {
            val closest = closest(question, candidates)
            val found = mutableListOf<RelatedEntry>()
            val texts = HashSet<String>()
            for (some in closest.chunked(READ_TOGETHER)) {
                val items = searchDao.items(some.map { it.entryId }).associateBy { it.entry.id }
                for (close in some) {
                    val entry = items[close.entryId] ?: continue
                    val shown = renderTokens(entry.entry.text, names).text
                    // Changed since it was read: its numbers are about another text.
                    if (hashOf(shown) != close.textHash) continue
                    val part = partsOf(shown).getOrNull(close.part) ?: continue
                    // "Tired" on thirty days would take every place: the newest stands for all of them.
                    if (texts.add(shown.trim().lowercase())) found += RelatedEntry(journal.toTimelineItem(entry), part)
                    if (found.size == MOST_RELATED) return@withContext found
                }
            }
            found
        }
    }

    /**
     * Keeps the model open until this is cancelled, so each question is answered sooner. [onOpen] runs once it is open; this only
     * returns when it can't be opened.
     */
    suspend fun keepOpen(onOpen: () -> Unit): DataResult<Unit> = dataCall {
        model.use {
            onOpen()
            awaitCancellation()
        }
    }

    /** Each entry that may be found, with its place among them, the newest first. */
    private suspend fun candidates(filter: SearchFilter): Map<Long, Int> = db.readTransaction {
        val people = nameMatches(filter.text, searchDao.peopleNames().map { it.id to it.name })
        val withWords = searchDao.ids(buildSearchQuery(filter, ENOUGH_WITH_WORDS, 0, people)).toSet()
        if (withWords.size >= ENOUGH_WITH_WORDS) return@readTransaction emptyMap()
        val ids = searchDao.ids(buildSearchQuery(filter.copy(text = ""), Int.MAX_VALUE, 0))
        HashMap<Long, Int>(ids.size * 2).apply { ids.forEachIndexed { i, id -> if (id !in withWords) put(id, i) } }
    }

    private class Close(val entryId: Long, val textHash: Long, val part: Int, val closeness: Float, val place: Int)

    /** Each candidate that was read, by its closest part. */
    private suspend fun closest(question: FloatArray, candidates: Map<Long, Int>): List<Close> {
        val all = mutableListOf<Close>()
        var after = Long.MIN_VALUE
        while (true) {
            val page = dao.page(version, after, PAGE)
            for (entry in page) {
                val place = candidates[entry.entryId] ?: continue
                var best: Close? = null
                for (part in 0 until entry.numbers.size / MEANING_BYTES) {
                    val close = closeness(question, entry.numbers, part * MEANING_BYTES)
                    if (best == null || close > best.closeness) best = Close(entry.entryId, entry.textHash, part, close, place)
                }
                best?.let { all += it }
            }
            if (page.size < PAGE) break
            after = page.last().entryId
        }
        return all.sortedWith(compareByDescending<Close> { it.closeness }.thenBy { it.place })
    }
}

/** From this many entries with the typed words on, related ones would only be in the way. */
const val ENOUGH_WITH_WORDS = 10

private const val MOST_RELATED = 5
private const val WRITE_TOGETHER = 10
private const val READ_TOGETHER = 10
private const val PAGE = 200

/** FNV-1a, 64 bits: tells a changed text from the one that was read. */
private fun hashOf(text: String): Long {
    var hash = -0x340d631b7bdddcdbL
    for (c in text) hash = (hash xor c.code.toLong()) * 0x100000001b3L
    return hash
}
