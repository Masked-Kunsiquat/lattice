package com.lattice.features.people

import com.lattice.core.data.model.DetailCategory

/**
 * Where `moveCategory` must put [id] (its index in the full list without it) so the shown
 * categories read as [shownOrder] (#170). [all] is the stored order, hidden ones included. The
 * moved category lands next to the shown one it passed last: right after it when it went down,
 * right before it when it went up, so hidden categories keep their places relative to the rest.
 * Null when the shown order did not change.
 */
internal fun fullIndexForShownMove(all: List<DetailCategory>, shownOrder: List<Long>, id: Long): Int? {
    val before = all.filter { !it.hidden }.map { it.id }
    val from = before.indexOf(id)
    val to = shownOrder.indexOf(id)
    if (from < 0 || to < 0 || before == shownOrder) return null
    val rest = all.map { it.id }.filter { it != id }
    return if (to > from) rest.indexOf(shownOrder[to - 1]) + 1 else rest.indexOf(shownOrder[to + 1])
}

/** This list with the item at [from] moved to [to]. */
internal fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply { add(to, removeAt(from)) }
