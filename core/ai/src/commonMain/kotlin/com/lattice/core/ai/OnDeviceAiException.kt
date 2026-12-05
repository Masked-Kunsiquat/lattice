// Copied from hangr (closet/app-android/core/data/src/commonMain/kotlin/com/closet/core/data/ai/OnDeviceAiException.kt) on 2026-12-04; merge into a shared core/ai in Phase 5.
package com.lattice.core.ai

/**
 * Platform-neutral failure from on-device AI (Gemini Nano). The platform layer maps ML Kit's
 * `GenAiException` codes onto [Reason] so features can show an actionable message without
 * importing any GMS type. [message] is [Reason.userMessage].
 */
class OnDeviceAiException(
    val reason: Reason,
    cause: Throwable? = null,
) : Exception(reason.userMessage, cause) {

    enum class Reason(val userMessage: String) {
        NOT_AVAILABLE("Suggestions aren't available right now. Check Settings → Suggestions."),
        BUSY("Suggestions are busy. Try again in a moment."),
        QUOTA_EXCEEDED("Suggestions have hit today's limit. Try again later."),
        BACKGROUND_BLOCKED("Suggestions only work while Lattice is open on screen."),
        REQUEST_TOO_LARGE("This entry is too long for suggestions. You can still save details by long-pressing a sentence."),
        NEEDS_UPDATE("Suggestions need a system update (AICore / Play services)."),
        FAILED("Couldn't find details this time. Try again."),
    }
}
