// Copied from hangr (closet/app-android/core/data/src/commonTest/kotlin/com/closet/core/data/ai/UnavailableNanoInitializerTest.kt) on 2026-12-04; merge into a shared core/ai in Phase 5.
package com.lattice.core.ai

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class UnavailableNanoInitializerTest {
    @Test fun emitsNotSupportedOnce() = runTest {
        assertEquals(listOf(NanoInitResult.NotSupported), UnavailableNanoInitializer.initNanoFlow().toList())
    }
}
