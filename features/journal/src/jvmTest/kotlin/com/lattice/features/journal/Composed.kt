package com.lattice.features.journal

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest

/** What [content] returns inside a composition: for helpers that read string resources. */
@OptIn(ExperimentalTestApi::class)
internal fun <T> composed(content: @Composable () -> T): T {
    var out: Result<T>? = null
    runComposeUiTest {
        setContent { out = Result.success(content()) }
        waitForIdle()
    }
    return checkNotNull(out) { "nothing was composed" }.getOrThrow()
}
