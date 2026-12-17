package com.lattice.core.data.util

import com.lattice.core.data.daylio.DaylioProblem

/**
 * A sealed class hierarchy representing structured application errors.
 * Replaces raw strings/throwables with domain-specific error objects.
 *
 * An [Exception] (not a bare Throwable): [getOrThrow] rethrows it, and exception-based callers
 * (the reminder workers, the suggestion run) catch `Exception`.
 */
sealed class AppError : Exception() {
    
    sealed class DatabaseError : AppError() {
        class NotFound : DatabaseError()
        data class ConstraintViolation(override val message: String) : DatabaseError()
        data class QueryError(override val cause: Throwable?) : DatabaseError()
    }

    sealed class ValidationError : AppError() {
        data class InvalidInput(override val message: String) : ValidationError()
        data class MissingField(val fieldName: String) : ValidationError()
        /** [handle] (lowercase, no `@`) already belongs to a person. */
        data class HandleTaken(val handle: String) : ValidationError()
        /** [tag] (lowercase, no `#`) already belongs to a tracker. */
        data class TagTaken(val tag: String) : ValidationError()

        /** Input a repository refused, and why: core/ui words it. */
        data class Refused(val problem: InputProblem) : ValidationError() {
            override val message: String get() = problem.name
        }

        /** A Daylio import refused, and why: the settings screen words it. */
        data class DaylioRefused(val problem: DaylioProblem) : ValidationError() {
            override val message: String get() = problem.name
        }
    }

    data class Unexpected(override val cause: Throwable?) : AppError()
}
