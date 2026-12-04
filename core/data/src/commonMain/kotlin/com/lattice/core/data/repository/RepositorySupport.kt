package com.lattice.core.data.repository

import androidx.room.deferredTransaction
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.dao.TrackerDao
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [block] in one immediate write transaction. DAO calls made inside it on the same coroutine
 * reuse the transaction's connection, so either all of them commit or none do.
 */
internal suspend fun <R> LatticeDatabase.writeTransaction(block: suspend () -> R): R =
    useWriterConnection { transactor -> transactor.immediateTransaction { block() } }

/**
 * Runs [block] in one read transaction, so every DAO read inside it sees the same committed
 * state (a consistent snapshot), even while a writer commits in between.
 */
internal suspend fun <R> LatticeDatabase.readTransaction(block: suspend () -> R): R =
    useReaderConnection { transactor -> transactor.deferredTransaction { block() } }

/**
 * Wraps [block] in a [DataResult]: an [AppError] passes through, any other exception becomes
 * [AppError.DatabaseError.QueryError], and [CancellationException] is rethrown.
 */
internal suspend fun <T> dataCall(block: suspend () -> T): DataResult<T> =
    try {
        DataResult.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: AppError) {
        DataResult.Error(e)
    } catch (e: Exception) {
        DataResult.Error(AppError.DatabaseError.QueryError(e))
    }

/**
 * True when [name] is non-empty and only letters, digits or `_`: the names the token parser can
 * match after a sigil. Handles and tracker tags must pass it.
 */
fun isTokenName(name: String): Boolean =
    name.isNotEmpty() && name.all { it.isLetterOrDigit() || it == '_' }

/** The emoji a tracker created from text gets until the user picks one. */
internal const val NEW_TRACKER_EMOJI = "🏷️"

/**
 * Returns the id of each tag (lowercased), creating the missing ones off the board: as `value`
 * when the tag is in [valued], else as `toggle`. Call it inside a write transaction.
 */
internal suspend fun ensureTrackerTags(
    dao: TrackerDao,
    tags: Collection<String>,
    valued: Set<String>,
): Map<String, Long> {
    val wanted = tags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
    if (wanted.isEmpty()) return emptyMap()
    val valuedLower = valued.mapTo(HashSet()) { it.trim().lowercase() }
    val ids = dao.getByTags(wanted).associateTo(LinkedHashMap()) { it.tag to it.id }
    var order = dao.maxBoardOrder() ?: -1
    for (tag in wanted) {
        if (tag in ids) continue
        order += 1
        ids[tag] = dao.insert(
            TrackerEntity(
                tag = tag,
                label = tag.replaceFirstChar { it.uppercaseChar() },
                emoji = NEW_TRACKER_EMOJI,
                kind = if (tag in valuedLower) TrackerKind.VALUE else TrackerKind.TOGGLE,
                onBoard = false,
                boardOrder = order,
            ),
        )
    }
    return wanted.associateWith { ids.getValue(it) }
}
