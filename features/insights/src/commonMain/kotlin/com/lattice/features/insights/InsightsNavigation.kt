package com.lattice.features.insights

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.lattice.core.data.search.SearchFilter
import kotlinx.serialization.Serializable

/** The Insights tab (#58), the fourth in the bottom bar. */
@Serializable
object InsightsDestination

/** [onSearch] opens search on a tracker row's "with" side; Back returns here. */
fun NavGraphBuilder.insightsScreen(onSearch: (SearchFilter) -> Unit) {
    composable<InsightsDestination> { InsightsScreen(onSearch) }
}
