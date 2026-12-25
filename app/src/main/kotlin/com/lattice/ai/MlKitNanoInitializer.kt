// Copied from hangr (closet/app-android/platform/gms/src/main/kotlin/com/closet/platform/gms/recommendations/NanoProvider.kt) on 2026-12-04; merge into a shared core/ai in Phase 5.
package com.lattice.ai

import co.touchlab.kermit.Logger
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.GenerativeModel
import com.lattice.core.ai.NanoInitResult
import com.lattice.core.ai.NanoInitializer
import com.lattice.core.ai.NanoSetupProblem
import com.lattice.core.ai.OnDeviceAiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transform

/**
 * [NanoInitializer] backed by the ML Kit GenAI Prompt API (Gemini Nano in AICore). Adapted from
 * hangr's `NanoProvider.initNanoFlow()`; Kermit instead of Timber.
 *
 * Sequence:
 *   1. `checkStatus()`; a thrown check ⇒ [NanoInitResult.Failed] (transient, not proof the device lacks Nano)
 *   2. UNAVAILABLE ⇒ [NanoInitResult.NotSupported]
 *   3. AVAILABLE ⇒ [NanoInitResult.Success] once the token limit is read (a failed read ⇒ Failed)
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
            emit(NanoInitResult.Failed(NanoSetupProblem.UNREACHABLE))
            return@flow
        }
        when (status) {
            FeatureStatus.UNAVAILABLE -> {
                log.d { "initNanoFlow: Nano not supported on this device" }
                emit(NanoInitResult.NotSupported)
            }

            FeatureStatus.AVAILABLE -> {
                log.d { "initNanoFlow: Nano already available" }
                emit(ready())
            }

            FeatureStatus.DOWNLOADABLE,
            FeatureStatus.DOWNLOADING,
            -> {
                log.d { "initNanoFlow: starting Nano model download" }
                var totalDownloadBytes = 0L
                // catch() on the download flow, not try around collect: an exception from downstream
                // (the collector) must reach it unchanged (flow exception transparency).
                // download() itself is called upstream too, so a synchronous throw is caught the same way.
                val progress = flow { emitAll(model().download()) }
                    .transform { download ->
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
                                emit(ready())
                            }

                            is DownloadStatus.DownloadFailed -> {
                                log.w { "initNanoFlow: download failed" }
                                emit(NanoInitResult.Failed(NanoSetupProblem.DOWNLOAD_FAILED))
                            }
                        }
                    }
                    .catch { e ->
                        if (e is CancellationException || e !is Exception) throw e
                        log.w { "initNanoFlow: download error ${e::class.simpleName}" }
                        emit(NanoInitResult.Failed(e.toSetUpProblem()))
                    }
                emitAll(progress)
            }

            else -> {
                log.w { "initNanoFlow: unknown feature status $status" }
                emit(NanoInitResult.Failed(NanoSetupProblem.UNREACHABLE))
            }
        }
    }

    /**
     * [NanoInitResult.Success] with the real token limit, or [NanoInitResult.Failed] if ML Kit
     * cannot report it (Success promises the limit was fetched).
     */
    private suspend fun ready(): NanoInitResult = try {
        NanoInitResult.Success(tokenLimit = model().getTokenLimit())
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        log.w { "getTokenLimit failed: ${e::class.simpleName}" }
        NanoInitResult.Failed(NanoSetupProblem.UNREACHABLE)
    }

    private companion object {
        /** Fixed copy only: never the SDK's exception text. */
        fun Throwable.toSetUpProblem(): NanoSetupProblem = when ((this as? GenAiException)?.let { mapGenAiErrorCode(it.errorCode) }) {
            OnDeviceAiException.Reason.NOT_AVAILABLE -> NanoSetupProblem.NOT_AVAILABLE
            OnDeviceAiException.Reason.NEEDS_UPDATE -> NanoSetupProblem.NEEDS_UPDATE
            OnDeviceAiException.Reason.BUSY -> NanoSetupProblem.BUSY
            OnDeviceAiException.Reason.QUOTA_EXCEEDED -> NanoSetupProblem.QUOTA_EXCEEDED
            else -> NanoSetupProblem.DOWNLOAD_FAILED
        }

        val log = Logger.withTag("MlKitNanoInitializer")
    }
}
