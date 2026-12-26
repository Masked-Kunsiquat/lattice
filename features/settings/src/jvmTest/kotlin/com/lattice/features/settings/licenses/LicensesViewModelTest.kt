package com.lattice.features.settings.licenses

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class LicensesViewModelTest {
    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(5_000) { block() } }

    @Test fun theListIsReadFromTheSource() {
        val vm = LicensesViewModel { LICENSES_JSON }
        val loaded = await { vm.state.first { it !is LicensesUiState.Loading } }
        assertIs<LicensesUiState.Loaded>(loaded)
        assertEquals(3, loaded.libraries.size)
    }

    @Test fun anUnreadableListSaysSo() {
        val vm = LicensesViewModel { error("no resource") }
        assertIs<LicensesUiState.Failed>(await { vm.state.first { it !is LicensesUiState.Loading } })
    }
}
