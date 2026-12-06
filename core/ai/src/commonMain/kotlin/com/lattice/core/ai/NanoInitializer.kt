// Copied from hangr (closet/app-android/core/data/src/commonMain/kotlin/com/closet/core/data/ai/NanoInitializer.kt) on 2026-12-04; merge into a shared core/ai in Phase 5.
package com.lattice.core.ai

import kotlinx.coroutines.flow.Flow

/**
 * Abstraction over the Gemini Nano init sequence.
 *
 * Init sequence:
 *   1. checkStatus() — isAvailable() gate
 *   2. download()    — streaming progress
 *   3. getTokenLimit()
 *   4. Set aiReady = true
 *
 * [initNanoFlow] emits [NanoInitResult.Downloading] zero or more times during
 * download, then emits exactly one terminal [NanoInitResult] ([NanoInitResult.Success],
 * [NanoInitResult.Failed], or [NanoInitResult.NotSupported]) and completes.
 */
interface NanoInitializer {
    /**
     * Runs the full Nano init sequence and emits progress + terminal result as a [Flow].
     *
     * - Caller is responsible for collecting in a coroutine scope (e.g. viewModelScope).
     * - The flow completes after emitting the terminal result.
     * - [NanoInitResult.Downloading] events carry a 0–100 percent value.
     */
    fun initNanoFlow(): Flow<NanoInitResult>
}
