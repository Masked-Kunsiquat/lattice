// Copied from hangr (closet/app-android/core/data/src/commonMain/kotlin/com/closet/core/data/ai/OnDeviceAiException.kt) on 2026-12-04; merge into a shared core/ai in Phase 5.
package com.lattice.core.ai

/**
 * Platform-neutral failure from on-device AI (Gemini Nano). The platform layer maps ML Kit's
 * `GenAiException` codes onto [Reason] so features can show an actionable message without
 * importing any GMS type. [message] is the reason's name; the journal words the [Reason].
 */
class OnDeviceAiException(
    val reason: Reason,
    cause: Throwable? = null,
) : Exception(reason.name, cause) {

    enum class Reason {
        NOT_AVAILABLE,
        BUSY,
        QUOTA_EXCEEDED,
        BACKGROUND_BLOCKED,
        REQUEST_TOO_LARGE,
        NEEDS_UPDATE,
        FAILED,
    }
}
