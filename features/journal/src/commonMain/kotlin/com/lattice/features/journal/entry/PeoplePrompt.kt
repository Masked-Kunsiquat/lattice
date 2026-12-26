package com.lattice.features.journal.entry

import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.text.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The prompt state shared by the entry form and the timeline composer. */
data class PeoplePrompt(
    /** Unknown lowercase handles that still need an answer. */
    val pending: Set<String> = emptySet(),
    /** Handles whose create call is running. */
    val adding: Set<String> = emptySet(),
    /** A create failure shown on that handle's row. */
    val errors: Map<String, UiText> = emptyMap(),
) {
    fun beginAdd(handle: String): PeoplePrompt = when {
        handle !in pending || handle in adding -> this
        else -> copy(adding = adding + handle, errors = errors - handle)
    }

    fun createFailed(handle: String, error: UiText): PeoplePrompt = if (handle !in pending) {
        this
    } else {
        copy(adding = adding - handle, errors = errors + (handle to error))
    }

    fun createCancelled(handle: String): PeoplePrompt = copy(adding = adding - handle)

    fun resolve(handle: String): PeoplePrompt = if (handle !in pending) {
        this
    } else {
        copy(
            pending = pending - handle,
            adding = adding - handle,
            errors = errors - handle,
        )
    }

    fun skip(handle: String): PeoplePrompt = if (handle in adding) this else resolve(handle)

    /** Dismissing an empty or busy prompt is a no-op. */
    fun dismiss(): PeoplePrompt = if (pending.isEmpty() || adding.isNotEmpty()) {
        this
    } else {
        copy(pending = emptySet(), errors = emptyMap())
    }
}

/** Shared prompt transitions and person creation. [change] applies atomically and returns the prior state. */
internal class PeoplePromptActions(
    private val scope: CoroutineScope,
    private val change: ((PeoplePrompt) -> PeoplePrompt) -> PeoplePrompt,
    private val onFinished: suspend () -> Unit,
) {
    fun add(
        handle: String,
        displayName: String,
        createPerson: suspend (displayName: String, handle: String) -> DataResult<Long>,
    ) {
        val before = change { it.beginAdd(handle) }
        if (handle !in before.pending || handle in before.adding) return

        scope.launch {
            val failure = try {
                when (val result = createPerson(displayName, handle)) {
                    is DataResult.Success -> null
                    is DataResult.Error -> personAddError(result.throwable)
                    DataResult.Loading -> GENERIC_ADD_ERROR
                }
            } catch (e: CancellationException) {
                val _ = change { it.createCancelled(handle) }
                throw e
            } catch (e: Exception) {
                GENERIC_ADD_ERROR
            }

            if (failure == null) {
                val beforeResolve = change { it.resolve(handle) }
                if (handle in beforeResolve.pending && beforeResolve.pending.size == 1) onFinished()
            } else {
                val _ = change { it.createFailed(handle, failure) }
            }
        }
    }

    fun skip(handle: String) {
        val before = change { it.skip(handle) }
        if (handle in before.pending && handle !in before.adding && before.pending.size == 1) finish()
    }

    fun dismiss() {
        val before = change { it.dismiss() }
        if (before.pending.isNotEmpty() && before.adding.isEmpty()) finish()
    }

    private fun finish() {
        scope.launch { onFinished() }
    }
}
