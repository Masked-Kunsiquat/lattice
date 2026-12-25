package com.lattice.features.settings.licences

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class LicencesViewModelTest {
    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(5_000) { block() } }

    @Test fun theListIsReadFromTheSource() {
        val vm = LicencesViewModel { LICENCES_JSON }
        val loaded = await { vm.state.first { it !is LicencesUiState.Loading } }
        assertIs<LicencesUiState.Loaded>(loaded)
        assertEquals(3, loaded.libraries.size)
    }

    @Test fun anUnreadableListSaysSo() {
        val vm = LicencesViewModel { error("no resource") }
        assertIs<LicencesUiState.Failed>(await { vm.state.first { it !is LicencesUiState.Loading } })
    }
}
