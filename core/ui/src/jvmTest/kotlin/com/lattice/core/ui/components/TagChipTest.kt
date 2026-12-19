package com.lattice.core.ui.components

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test

/** A row's tracker and "with" chips (#129): text only, never a control of their own. */
@OptIn(ExperimentalTestApi::class)
class TagChipTest {
    @Test fun aTagChipIsTextOnly() = runComposeUiTest {
        setContent { LatticeTheme { TagChip("\u2615 coffee 2") } }
        onNodeWithText("\u2615 coffee 2")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Role))
    }
}
