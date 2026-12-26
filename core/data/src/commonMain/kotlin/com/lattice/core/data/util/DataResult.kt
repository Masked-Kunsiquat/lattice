package com.lattice.core.data.util

/** What a one-shot read or write came to: its value, or why it failed. */
sealed interface DataResult<out T> {
    data class Success<T>(val data: T) : DataResult<T>
    data class Error(val throwable: Throwable) : DataResult<Nothing>
}

/**
 * The value of a [DataResult.Success], for callers whose own error handling is exception-based
 * (WorkManager workers, the suggestion run). A [DataResult.Error] rethrows its cause.
 */
fun <T> DataResult<T>.getOrThrow(): T = when (this) {
    is DataResult.Success -> data
    is DataResult.Error -> throw throwable
}
