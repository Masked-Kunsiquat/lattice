package com.lattice.features.journal.entry.read

import com.lattice.core.ai.DetailSuggester
import com.lattice.core.ai.NanoInitResult
import com.lattice.core.ai.NanoInitializer
import com.lattice.core.ai.RawSuggestion
import com.lattice.core.ai.SuggestionRequest
import com.lattice.core.data.settings.SuggestionSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

/** A [DetailSuggester] that records every request and answers with [answer] (which may throw or suspend). */
internal class ScriptedSuggester(
    var answer: suspend (SuggestionRequest) -> List<RawSuggestion> = { emptyList() },
) : DetailSuggester {
    val requests = mutableListOf<SuggestionRequest>()

    override suspend fun suggest(request: SuggestionRequest): List<RawSuggestion> {
        requests += request
        return answer(request)
    }
}

internal class FakeSuggestionSettings(on: Boolean) : SuggestionSettings {
    private val flow = MutableStateFlow(on)
    override val enabled: Flow<Boolean> = flow
    override suspend fun setEnabled(enabled: Boolean) {
        flow.value = enabled
    }
}

/** Nano that is ready at once. */
internal object ReadyNano : NanoInitializer {
    override fun initNanoFlow(): Flow<NanoInitResult> = flowOf(NanoInitResult.Success(tokenLimit = 4096))
}
