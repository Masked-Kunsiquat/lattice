// Copied from hangr (closet/app-android/platform/gms/src/main/kotlin/com/closet/platform/gms/recommendations/NanoProvider.kt) on 2026-12-04; merge into a shared core/ai in Phase 5.
package com.lattice.ai

import co.touchlab.kermit.Logger
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.GenerativeModel
import com.lattice.core.ai.NanoInitResult
import com.lattice.core.ai.NanoInitializer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * [NanoInitializer] backed by the ML Kit GenAI Prompt API (Gemini Nano in AICore). Adapted from
 * hangr's `NanoProvider.initNanoFlow()`; Kermit instead of Timber.
 *
 * Sequence:
 *   1. `checkStatus()`; a thrown check ⇒ [NanoInitResult.Failed] (transient, not proof the device lacks Nano)
 *   2. UNAVAILABLE ⇒ [NanoInitResult.NotSupported]
 *   3. AVAILABLE ⇒ [NanoInitResult.Success]
 *   4. DOWNLOADABLE / DOWNLOADING ⇒ [NanoInitResult.Downloading] (0..99) …, then Success or Failed
 *
 * The model download runs in AICore (a system app), so Lattice needs no network permission.
 */
class MlKitNanoInitializer(
    private val model: () -> GenerativeModel = { NanoModel.client },
) : NanoInitializer {

    override fun initNanoFlow(): Flow<NanoInitResult> = flow {
        log.d { "initNanoFlow: checking Nano availability" }
        val status = try {
            model().checkStatus()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            log.w { "initNanoFlow: checkStatus threw ${e::class.simpleName}" }
            emit(NanoInitResult.Failed("Couldn't reach on-device AI. Try again later."))
            return@flow
        }
        when (status) {
            FeatureStatus.UNAVAILABLE -> {
                log.d { "initNanoFlow: Nano not supported on this device" }
                emit(NanoInitResult.NotSupported)
            }

            FeatureStatus.AVAILABLE -> {
                log.d { "initNanoFlow: Nano already available" }
                emit(NanoInitResult.Success(tokenLimit = readTokenLimit()))
            }

            FeatureStatus.DOWNLOADABLE,
            FeatureStatus.DOWNLOADING -> {
                log.d { "initNanoFlow: starting Nano model download" }
                try {
                    var totalDownloadBytes = 0L
                    model().download().collect { download ->
                        when (download) {
                            is DownloadStatus.DownloadStarted -> {
                                totalDownloadBytes = download.bytesToDownload
                                emit(NanoInitResult.Downloading(0))
                            }
                            is DownloadStatus.DownloadProgress -> {
                                val percent = if (totalDownloadBytes > 0L) {
                                    (download.totalBytesDownloaded * 100L / totalDownloadBytes)
                                        .toInt()
                                        .coerceIn(0, 99)
                                } else {
                                    0
                                }
                                emit(NanoInitResult.Downloading(percent))
                            }
                            is DownloadStatus.DownloadCompleted -> {
                                log.d { "initNanoFlow: download complete" }
                                emit(NanoInitResult.Success(tokenLimit = readTokenLimit()))
                            }
                            is DownloadStatus.DownloadFailed -> {
                                log.w { "initNanoFlow: download failed" }
                                emit(NanoInitResult.Failed("Nano model download failed"))
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    log.w { "initNanoFlow: download error ${e::class.simpleName}" }
                    emit(NanoInitResult.Failed(e.message ?: "Unknown error during Nano download"))
                }
            }

            else -> {
                log.w { "initNanoFlow: unknown feature status $status" }
                emit(NanoInitResult.Failed("Couldn't reach on-device AI. Try again later."))
            }
        }
    }

    /** Real token limit, or 0 ("unknown") if ML Kit can't report it. */
    private suspend fun readTokenLimit(): Int = try {
        model().getTokenLimit()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        log.w { "getTokenLimit failed: ${e::class.simpleName}" }
        0
    }

    private companion object {
        val log = Logger.withTag("MlKitNanoInitializer")
    }
}
