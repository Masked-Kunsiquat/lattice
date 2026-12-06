// Copied from hangr (closet/app-android/core/data/src/commonMain/kotlin/com/closet/core/data/ai/UnavailableNanoInitializer.kt) on 2026-12-04; merge into a shared core/ai in Phase 5.
package com.lattice.core.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** A [NanoInitializer] for platforms without Gemini Nano: reports [NanoInitResult.NotSupported] once. */
object UnavailableNanoInitializer : NanoInitializer {
    override fun initNanoFlow(): Flow<NanoInitResult> = flowOf(NanoInitResult.NotSupported)
}
