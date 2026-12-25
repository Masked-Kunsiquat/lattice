package com.lattice.features.people

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class LabelFiltersTest {
    private val labels = listOf(RelationshipLabel(1, "Family", "family", 0), RelationshipLabel(4, "Neighbour", null, 3))

    @Test fun aChipSelectsItsLabelAndAllClearsIt() = runComposeUiTest {
        val picks = mutableListOf<Long?>()
        var selected by mutableStateOf<Long?>(null)
        setContent {
            LatticeTheme {
                LabelFilters(labels, selected) {
                    picks += it
                    selected = it
                }
            }
        }
        onNodeWithTag("filter-all").assertIsSelected()
        onNodeWithTag("filter-4").assertIsNotSelected().performClick()
        onNodeWithTag("filter-4").assertIsSelected()
        onNodeWithTag("filter-all").assertIsNotSelected().performClick()
        onNodeWithTag("filter-all").assertIsSelected()
        onNodeWithTag("filter-1").assertIsNotSelected()
        assertEquals(listOf<Long?>(4, null), picks)
    }
}
