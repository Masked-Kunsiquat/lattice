package com.lattice.data

import android.net.Uri

/**
 * The callback waiting for one picker's result. It lives outside the activity (see
 * [DocumentCallbacks]), so a result that reaches a recreated activity's launcher (rotation, a
 * dark-mode switch) still finds the callback the screen set; those callbacks only call ViewModel
 * methods, and the ViewModel survives the recreation.
 */
class PendingPick<T> {
    private var onResult: ((T) -> Unit)? = null

    /** Waits for the next result; replaces any earlier wait. */
    fun expect(onResult: (T) -> Unit) {
        this.onResult = onResult
    }

    /** Hands [result] to the waiting callback once; null (the picker was cancelled) just stops waiting. */
    fun deliver(result: T?) {
        val callback = onResult
        onResult = null
        if (result != null) callback?.invoke(result)
    }
}

/**
 * The process-wide pending callbacks of [DocumentIo]'s three pickers (a Koin single). After process
 * death they are empty, so a result that arrives then is dropped and the owner picks again.
 */
class DocumentCallbacks {
    val create = PendingPick<Uri>()
    val open = PendingPick<Uri>()
    val folder = PendingPick<Uri>()
}
