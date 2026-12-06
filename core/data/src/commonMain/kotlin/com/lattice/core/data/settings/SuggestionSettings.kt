package com.lattice.core.data.settings

import kotlinx.coroutines.flow.Flow

interface SuggestionSettings {
    val enabled: Flow<Boolean>
    suspend fun setEnabled(enabled: Boolean)
}
