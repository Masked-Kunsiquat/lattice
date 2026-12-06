// Copied from hangr (closet/app-android/core/data/src/commonMain/kotlin/com/closet/core/data/ai/NanoAvailability.kt) on 2026-12-04; merge into a shared core/ai in Phase 5.
package com.lattice.core.ai

/**
 * The persisted outcome of the last Gemini Nano init (see [NanoInitResult]), so the app can say why
 * on-device AI isn't usable. [UNKNOWN] means no init has run yet.
 */
enum class NanoAvailability { READY, DOWNLOADING, NOT_SUPPORTED, FAILED, UNKNOWN }
