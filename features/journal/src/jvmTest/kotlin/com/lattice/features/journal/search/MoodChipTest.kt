package com.lattice.features.journal.search

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.mood.Face
import com.lattice.core.data.search.MoodRange
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

/** A mood chip shows faces but reads as words (#132). */
@OptIn(ExperimentalTestApi::class)
class MoodChipTest {
    private fun removeLabel(range: MoodRange): String? {
        var found: String? = null
        runComposeUiTest {
            setContent {
                LatticeTheme {
                    val chips = chipsFor(SearchFilter(mood = range), emptyList(), emptyList(), LocalDate(2026, 12, 16))
                    SearchChips(chips, onFilter = {}, onPick = {}, onMoreFilters = {})
                }
            }
            val labels = onAllNodes(SemanticsMatcher("has a click label") { it.config.getOrNull(SemanticsActions.OnClick)?.label != null })
                .fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.label }
            found = labels.firstOrNull { it.startsWith("Remove") }
        }
        return found
    }

    @Test fun aMoodChipReadsAsWords() {
        assertEquals("Remove Good", removeLabel(MoodRange(Face.GOOD, Face.GOOD)))
        assertEquals("Remove Bad to Good", removeLabel(MoodRange(Face.BAD, Face.GOOD)))
        // Whichever end was picked first, it reads low to high.
        assertEquals("Remove Bad to Good", removeLabel(MoodRange(Face.GOOD, Face.BAD)))
    }
}
