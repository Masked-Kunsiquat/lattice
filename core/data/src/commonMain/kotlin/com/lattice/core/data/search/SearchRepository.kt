package com.lattice.core.data.search

import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.dataCall
import com.lattice.core.data.repository.readTransaction
import com.lattice.core.data.util.DataResult

/** Journal search (#39): entries matching a [SearchFilter], newest first. Never logs the filter or results. */
class SearchRepository(
    private val db: LatticeDatabase,
    private val journal: JournalRepository,
) {
    private val dao = db.searchDao()

    /**
     * A page of matches, newest first; an empty filter finds nothing. [limit] is held to 1..500
     * (SQLite reads a negative limit as none). [count] is a separate read, so a "Show N entries"
     * figure can briefly differ from the list while an entry is being saved.
     */
    suspend fun search(filter: SearchFilter, limit: Int = 50, offset: Int = 0): DataResult<List<TimelineItem>> = dataCall {
        if (filter.isEmpty) return@dataCall emptyList()
        // One read transaction, so the rows loaded are the ones the filter matched.
        db.readTransaction {
            val ids = dao.ids(buildSearchQuery(filter, limit.coerceIn(1, MAX_SEARCH_PAGE), offset.coerceAtLeast(0)))
            if (ids.isEmpty()) return@readTransaction emptyList()
            val byId = dao.items(ids).associateBy { it.entry.id }
            ids.mapNotNull { byId[it]?.let(journal::toTimelineItem) }
        }
    }

    /** How many entries match; 0 for an empty filter. */
    suspend fun count(filter: SearchFilter): DataResult<Int> = dataCall {
        if (filter.isEmpty) 0 else dao.count(buildCountQuery(filter))
    }

    /** The [kind] tokens (places or contexts) used in entries, most used first: the quick pickers' choices. */
    suspend fun usedTokens(kind: ContextKind): DataResult<List<String>> = dataCall { dao.usedTokens(kind) }

}

/** The most rows one [SearchRepository.search] call returns. */
internal const val MAX_SEARCH_PAGE = 500
