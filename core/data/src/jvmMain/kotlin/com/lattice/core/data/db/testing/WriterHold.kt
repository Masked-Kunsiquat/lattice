package com.lattice.core.data.db.testing

import androidx.room.RoomDatabase
import androidx.room.useWriterConnection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Runs [block] while another coroutine holds this database's writer connection, so every write
 * started inside [block] waits until it returns. That is how a test keeps a save pending. The
 * writer is released and its holder joined in `finally`: a failed assertion or a timeout inside
 * [block] cannot leave the connection held for later tests. For JVM tests in any module.
 */
fun <T> RoomDatabase.withWriterHeld(block: () -> T): T {
    val held = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val holder = CoroutineScope(Dispatchers.IO).launch {
        useWriterConnection {
            held.complete(Unit)
            release.await()
        }
    }
    try {
        runBlocking { withTimeout(HOLD_TIMEOUT_MS) { held.await() } }
        return block()
    } finally {
        release.complete(Unit)
        runBlocking { withTimeout(HOLD_TIMEOUT_MS) { holder.join() } }
    }
}

private const val HOLD_TIMEOUT_MS = 10_000L
