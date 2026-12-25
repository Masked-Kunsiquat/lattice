package com.lattice.core.data.search

import androidx.room.RoomRawQuery
import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.db.Converters
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.TrackerKind

/** How the database stores [TrackerKind.VALUE], bound into the tracker conditions. */
private val VALUE_KIND = Converters().trackerKindToDb(TrackerKind.VALUE)

/**
 * The ids of the entries [filter] matches, newest first. Every value is bound, never written into the SQL.
 * [named] holds, for each of the text's search terms, the people whose shown name holds it ([nameMatches]).
 */
internal fun buildSearchQuery(filter: SearchFilter, limit: Int, offset: Int, named: List<List<Long>> = emptyList()): RoomRawQuery {
    val (from, where, args) = parts(filter, named)
    return raw("SELECT e.id $from$where ORDER BY e.occurred_at DESC, e.id DESC LIMIT ? OFFSET ?", args + limit.toLong() + offset.toLong())
}

/** How many entries [filter] matches. */
internal fun buildCountQuery(filter: SearchFilter, named: List<List<Long>> = emptyList()): RoomRawQuery {
    val (from, where, args) = parts(filter, named)
    return raw("SELECT count(*) $from$where", args)
}

private data class Parts(val from: String, val where: String, val args: List<Any>)

private fun parts(filter: SearchFilter, named: List<List<Long>>): Parts {
    val conditions = mutableListOf<String>()
    val args = mutableListOf<Any>()
    val terms = searchTerms(filter.text)
    // A term some person's shown name holds also finds the entries mentioning them (#143); every other
    // term goes into the one index match, which then drives the query (CROSS JOIN keeps that order).
    val plain = terms.filterIndexed { i, _ -> named.getOrNull(i).isNullOrEmpty() }
    val from = if (plain.isNotEmpty()) {
        args += plain.joinToString(" ") { it.match() }
        conditions += "entries_fts MATCH ?"
        "FROM entries_fts f CROSS JOIN entries e ON e.id = f.rowid"
    } else {
        "FROM entries e"
    }
    terms.forEachIndexed { i, term ->
        val people = named.getOrNull(i).orEmpty()
        if (people.isEmpty()) return@forEachIndexed
        val marks = people.joinToString(", ") { "?" }
        conditions += if (plain.isEmpty()) {
            // With only name terms, use indexed ID sets to avoid scanning every entry.
            "e.id IN (SELECT rowid FROM entries_fts WHERE entries_fts MATCH ? UNION " +
                "SELECT entry_id FROM entry_mentions WHERE person_id IN ($marks))"
        } else {
            // A plain term already drives the outer query through FTS. Probe mentions only for
            // those candidate entries instead of materializing every entry for the named people.
            "(e.id IN (SELECT rowid FROM entries_fts WHERE entries_fts MATCH ?) OR " +
                "EXISTS (SELECT 1 FROM entry_mentions m WHERE m.entry_id = e.id AND m.person_id IN ($marks)))"
        }
        args += term.match()
        args.addAll(people)
    }

    for (p in filter.people) {
        val with = "EXISTS (SELECT 1 FROM entry_contacts c WHERE c.entry_id = e.id AND c.person_id = ?)"
        val mentioned = "EXISTS (SELECT 1 FROM entry_mentions m WHERE m.entry_id = e.id AND m.person_id = ?)"
        when (p.how) {
            PersonFilter.How.WITH -> {
                conditions += with
                args += p.personId
            }

            PersonFilter.How.MENTIONED -> {
                conditions += mentioned
                args += p.personId
            }

            PersonFilter.How.EITHER -> {
                conditions += "($with OR $mentioned)"
                args += p.personId
                args += p.personId
            }
        }
    }

    filter.mood?.valenceBounds()?.let { b ->
        conditions += "e.valence IS NOT NULL AND e.valence <= ?"
        args += b.atMost
        b.aboveExclusive?.let {
            conditions += "e.valence > ?"
            args += it
        }
    }

    for (t in filter.trackers) {
        val days = "SELECT en.local_date FROM tracker_events te JOIN entries en ON en.id = te.entry_id " +
            "JOIN trackers tr ON tr.id = te.tracker_id WHERE te.tracker_id = ? GROUP BY en.local_date"
        // The day's amount. A count or toggle tracker counts a tap with no value as 1, as the day's total in
        // `JournalRepository.trackerDay` does. A value tracker sums only real values (a bare `#sleep` is not an
        // hour, as in Insights, #124): `sum` skips nulls, and a day with none gives null, which matches neither test.
        val amount = "sum(CASE WHEN tr.kind = ? THEN te.value ELSE coalesce(te.value, 1) END)"
        when (val test = t.test) {
            TrackerTest.Had -> {
                conditions += "e.local_date IN ($days)"
                args += t.trackerId
            }

            TrackerTest.DidNotHave -> {
                conditions += "e.local_date NOT IN ($days)"
                args += t.trackerId
            }

            is TrackerTest.AtLeast -> {
                conditions += "e.local_date IN ($days HAVING $amount >= ?)"
                args += t.trackerId
                args += VALUE_KIND
                args += test.n
            }

            is TrackerTest.Below -> {
                conditions += "e.local_date IN ($days HAVING $amount < ?)"
                args += t.trackerId
                args += VALUE_KIND
                args += test.n
            }
        }
    }

    if (filter.places.isNotEmpty()) {
        val marks = filter.places.joinToString(", ") { "?" }
        conditions += "EXISTS (SELECT 1 FROM entry_contexts x WHERE x.entry_id = e.id AND x.kind = ? AND x.value IN ($marks))"
        args += ContextKind.PLACE.stored()
        args.addAll(filter.places.map { it.lowercase() })
    }
    for (context in filter.contexts) {
        conditions += "EXISTS (SELECT 1 FROM entry_contexts x WHERE x.entry_id = e.id AND x.kind = ? AND x.value = ?)"
        args += ContextKind.CONTEXT.stored()
        args += context.lowercase()
    }

    filter.kind?.let {
        conditions += "e.kind = ?"
        args += it.stored()
    }
    filter.dates?.let { d ->
        conditions += "e.local_date BETWEEN ? AND ?"
        args += minOf(d.from, d.to).toString()
        args += maxOf(d.from, d.to).toString()
    }

    val where = if (conditions.isEmpty()) "" else " WHERE " + conditions.joinToString(" AND ")
    return Parts(from, where, args)
}

/** As `Converters` stores enums: the lowercase name. */
private fun EntryKind.stored(): String = name.lowercase()
private fun ContextKind.stored(): String = name.lowercase()

private fun raw(sql: String, args: List<Any>): RoomRawQuery = RoomRawQuery(sql) { s ->
    args.forEachIndexed { i, a ->
        when (a) {
            is Long -> s.bindLong(i + 1, a)
            is Double -> s.bindDouble(i + 1, a)
            is String -> s.bindText(i + 1, a)
            else -> error("unsupported search argument ${a::class}")
        }
    }
}
