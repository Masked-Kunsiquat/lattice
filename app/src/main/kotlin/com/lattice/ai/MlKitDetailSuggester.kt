package com.lattice.ai

import co.touchlab.kermit.Logger
import com.google.mlkit.genai.common.ExperimentalGenAiApi
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Feature
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.google.mlkit.genai.prompt.generateTypedContentRequest
import com.lattice.core.ai.DetailPrompt
import com.lattice.core.ai.DetailSuggester
import com.lattice.core.ai.OnDeviceAiException
import com.lattice.core.ai.RawSuggestion
import com.lattice.core.ai.SuggestionRequest
import kotlinx.coroutines.CancellationException

/** The one Gemini Nano client, created on first use (never in tests that only build the graph). */
/**
 * One client for the process, shared by setup and suggestions, and never closed on purpose:
 * closing it would break the next search, and AICore releases it when the process ends.
 */
internal object NanoModel {
    val client: GenerativeModel by lazy { Generation.getClient() }
}

/**
 * [DetailSuggester] backed by Gemini Nano (ML Kit GenAI Prompt API, on-device in AICore).
 *
 * Tries structured output ([NanoDetailReply]) first, as hangr does; falls back once to plain text
 * ([DetailPrompt.parsePlain]) when structured output is unavailable, has no candidate, or fails in a
 * way [shouldFallBackToPlainText] accepts. An empty typed reply is a valid "no facts" answer and is
 * returned as is. Every other failure becomes an [OnDeviceAiException].
 *
 * Returns raw suggestions with the category number mapped to the request's category name; the
 * caller grounds them. Never logs the prompt, the entry or the reply.
 */
class MlKitDetailSuggester(
    private val model: () -> GenerativeModel = { NanoModel.client },
) : DetailSuggester {

    override suspend fun suggest(request: SuggestionRequest): List<RawSuggestion> {
        if (request.sentences.isEmpty()) return emptyList()
        return try {
            val model = model()
            if (model.checkStatus() != FeatureStatus.AVAILABLE) {
                throw OnDeviceAiException(OnDeviceAiException.Reason.NOT_AVAILABLE)
            }
            val contentRequest = generateContentRequest(TextPart(DetailPrompt.build(request))) {
                temperature = 0.2f
                topK = 40
                maxOutputTokens = 512
            }
            val typed = generateStructured(model, contentRequest)
            typed?.toRawSuggestions(request.categories)
                ?: DetailPrompt.parsePlain(generatePlain(model, contentRequest), request.categories)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            log.w { "suggest failed: ${e.describe()}" }
            throw e.toOnDeviceAiException()
        }
    }

    /**
     * The typed reply, or null to fall back to plain text. Structured output is experimental in ML Kit
     * 1.0.0; if it changes or goes away, the plain-text reply still works.
     */
    @OptIn(ExperimentalGenAiApi::class)
    private suspend fun generateStructured(
        model: GenerativeModel,
        request: GenerateContentRequest,
    ): NanoDetailReply? {
        val available = try {
            Feature.STRUCTURED_OUTPUT in model.getAvailableFeatures()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            log.d { "getAvailableFeatures failed (${e.describe()}); using plain text" }
            false
        }
        if (!available) return null
        val reply = try {
            val response = model.generateContent(generateTypedContentRequest(request, NanoDetailReply::class))
            typedResponseOrNull(response.candidates.map { it.response })
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (!shouldFallBackToPlainText(e)) throw e
            log.d { "Structured output failed (${e.describe()}); falling back to plain text" }
            return null
        }
        if (reply == null) log.d { "Structured output returned no candidate; falling back to plain text" }
        return reply
    }

    /** The plain reply; a reply with no text is "no facts" (an empty list), as an empty typed reply is. */
    private suspend fun generatePlain(model: GenerativeModel, request: GenerateContentRequest): String =
        model.generateContent(request).candidates.firstOrNull()?.text.orEmpty()

    private companion object {
        val log = Logger.withTag("MlKitDetailSuggester")

        /** Class and error code only: an exception message could quote the prompt or the reply. */
        fun Throwable.describe(): String =
            if (this is GenAiException) "GenAiException($errorCode)" else this::class.simpleName.orEmpty()
    }
}
