package com.lattice.core.data.backup

import com.lattice.core.data.db.BUILTIN_CATEGORIES
import com.lattice.core.data.db.BUILTIN_LABELS

/**
 * Whether [snapshot] is what [BackupRepository.replaceAll] leaves after importing [doc]: every row
 * of [doc] is in [snapshot], and every row of [snapshot] that [doc] lacks is a built-in category or
 * label that replaceAll restored because [doc] has none with its `builtin_key` (a file
 * edited by hand). Every other table must hold exactly [doc]'s rows. The document's own fields
 * (app, format version, export time) are ignored; snoozes are in neither.
 *
 * The commit check for an import without photos: true means the transaction committed (or the
 * journal already held exactly this, which is the same outcome).
 */
internal fun importApplied(snapshot: BackupDocument, doc: BackupDocument): Boolean {
    fun BackupDocument.exactTables(): List<Set<Any>> = listOf(
        entries.toSet(), trackers.toSet(), trackerEvents.toSet(), people.toSet(), personHandles.toSet(),
        contacts.toSet(), mentions.toSet(), contexts.toSet(), details.toSet(), dates.toSet(), gifts.toSet(),
        personLabels.toSet(), personLinks.toSet(), stayInTouch.toSet(), photos.toSet(), personPhotos.toSet(),
    )
    if (snapshot.exactTables() != doc.exactTables()) return false
    return withRestoredBuiltIns(snapshot.detailCategories, doc.detailCategories, BUILTIN_CATEGORIES) { it.builtinKey } &&
        withRestoredBuiltIns(snapshot.relationshipLabels, doc.relationshipLabels, BUILTIN_LABELS) { it.builtinKey }
}

/**
 * [stored] holds every row of [imported], and each other row is one of [builtIns] (as replaceAll
 * restores them: by key) whose key [imported] lacks, at most one per key.
 */
private fun <T> withRestoredBuiltIns(
    stored: List<T>,
    imported: List<T>,
    builtIns: List<Pair<String, String>>,
    key: (T) -> String?,
): Boolean {
    val restorable = builtIns.mapTo(HashSet()) { it.first }
    val storedSet = stored.toSet()
    if (!storedSet.containsAll(imported)) return false
    val importedKeys = imported.mapNotNullTo(HashSet(), key)
    val extra = storedSet - imported.toSet()
    val extraKeys = extra.map(key)
    return extraKeys.all { it != null && it in restorable && it !in importedKeys } && extraKeys.toSet().size == extraKeys.size
}
