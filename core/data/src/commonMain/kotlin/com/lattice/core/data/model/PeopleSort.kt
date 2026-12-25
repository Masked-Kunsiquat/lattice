package com.lattice.core.data.model

import com.lattice.core.data.search.indexWords

/** How a list of people is ordered. "Seen" is the last day marked "with": a mention never counts. */
enum class PeopleSort {
    /** Most recently seen first. */
    RECENT,

    /** Longest ago first. */
    OLDEST,
    NAME_AZ,
    NAME_ZA,
    ;

    /**
     * [people] in this order. Someone never seen goes last in both date orders, and ties go by name.
     * Names compare without case or accents, as search folds them.
     */
    fun sort(people: List<PersonSummary>): List<PersonSummary> {
        val keyed = people.map { it to indexWords(it.displayName).joinToString(" ") }
        val byName = compareBy<Pair<PersonSummary, String>>({ it.second }, { it.first.displayName }, { it.first.id })
        val order = when (this) {
            RECENT -> compareBy<Pair<PersonSummary, String>> { it.first.lastWith == null }.thenByDescending { it.first.lastWith }.then(byName)
            OLDEST -> compareBy<Pair<PersonSummary, String>> { it.first.lastWith == null }.thenBy { it.first.lastWith }.then(byName)
            NAME_AZ -> byName
            NAME_ZA -> byName.reversed()
        }
        return keyed.sortedWith(order).map { it.first }
    }

    companion object {
        val DEFAULT = RECENT

        /** The order stored as [name]; [DEFAULT] when none is, or it is unknown. */
        fun ofName(name: String?): PeopleSort = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
