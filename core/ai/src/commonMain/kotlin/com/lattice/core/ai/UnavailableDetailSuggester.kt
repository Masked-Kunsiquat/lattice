package com.lattice.core.ai

/** A [DetailSuggester] for platforms without on-device AI. */
class UnavailableDetailSuggester : DetailSuggester {
    override suspend fun suggest(request: SuggestionRequest): List<RawSuggestion> =
        throw OnDeviceAiException(OnDeviceAiException.Reason.NOT_AVAILABLE)
}
