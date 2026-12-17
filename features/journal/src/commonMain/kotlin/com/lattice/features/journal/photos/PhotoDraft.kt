package com.lattice.features.journal.photos

import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_photos_while_saving
import kotlinx.coroutines.CancellationException

internal val PHOTO_ADD_ERROR: UiText = InputProblem.PHOTO_CANT_ADD.text()

/** Shown when photos arrive while the draft is being saved: they are not added. */
internal val PHOTO_SAVING_ERROR: UiText = uiText(Res.string.message_photos_while_saving)

/** The `SavedStateHandle` key holding a draft's staged photos as `"<w>|<h>|<fileName>"` (never bytes). */
internal const val STAGED_PHOTOS_KEY = "staged_photos"

/** Saveable form: an `ArrayList`, which every platform's saved state accepts. */
internal fun List<PhotoRef>.toSaved(): ArrayList<String> =
    ArrayList(map { "${it.width}|${it.height}|${it.fileName}" })

/**
 * Rebuilds the rows from [saved], keeping only photos whose files are still on disk (a file swept
 * meanwhile is dropped). It checks that the file exists, never that it decrypts: a read can fail for
 * a moment (Keystore), and a dropped name is lost from the draft. A name in [kept] (the entry's own
 * saved photos) is never checked: dropping one would delete its files on the next save.
 * Null when nothing was saved.
 */
internal suspend fun restoreStaged(
    saved: List<String>?,
    store: PhotoStore,
    kept: Set<String> = emptySet(),
): List<PhotoRef>? {
    if (saved == null) return null
    return saved.mapNotNull { entry ->
        val parts = entry.split('|', limit = 3)
        val width = parts.getOrNull(0)?.toIntOrNull()
        val height = parts.getOrNull(1)?.toIntOrNull()
        val name = parts.getOrNull(2)
        if (width == null || height == null || name.isNullOrEmpty()) return@mapNotNull null
        if (name !in kept && !store.exists(name)) null else PhotoRef(name, width, height)
    }
}

/**
 * The draft after a restore: the photos already in it (added while the restore was still checking
 * files), then the [restored] ones it does not hold yet.
 */
internal fun List<PhotoRef>.mergeRestored(restored: List<PhotoRef>): List<PhotoRef> =
    this + restored.filter { p -> none { it.fileName == p.fileName } }

/** What adding a batch produced: the photos that were stored, and whether any were refused. */
internal class StagedBatch(val added: List<PhotoRef>, val refused: Boolean)

/** Reads and adds each source in order. One bad photo never stops the rest. */
internal suspend fun stagePhotos(sources: List<suspend () -> ByteArray>, store: PhotoStore): StagedBatch {
    val added = mutableListOf<PhotoRef>()
    var refused = false
    for (source in sources) {
        try {
            when (val r = store.add(source())) {
                is DataResult.Success -> added += PhotoRef(r.data.fileName, r.data.width, r.data.height)
                else -> refused = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Unreadable source (revoked grant, I/O error). Nothing about the photo is logged.
            refused = true
        }
    }
    return StagedBatch(added, refused)
}
