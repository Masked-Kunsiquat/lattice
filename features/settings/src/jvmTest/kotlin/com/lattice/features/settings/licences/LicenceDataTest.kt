package com.lattice.features.settings.licences

import kotlin.test.Test
import kotlin.test.assertEquals

class LicenceDataTest {
    private val libraries = parseLicences(LICENCES_JSON)

    @Test fun librariesAreSortedByNameIgnoringCase() {
        assertEquals(listOf("Alpha", "Orphan", "zeta"), libraries.map { it.name })
    }

    @Test fun aLibraryCarriesItsVersionWebsiteAndLicenceText() {
        val zeta = libraries.single { it.id == "b:zeta" }
        assertEquals("2.0", zeta.version)
        assertEquals("https://zeta.example", zeta.website)
        assertEquals(listOf(LicenceText("Apache 2.0", "https://apache.example", "APACHE TEXT")), zeta.licences)
    }

    @Test fun termsWithoutTextKeepTheirLinkAndOrder() {
        val alpha = libraries.single { it.id == "a:alpha" }
        assertEquals(
            listOf(LicenceText("Some Terms", "https://terms.example", null), LicenceText("Apache 2.0", "https://apache.example", "APACHE TEXT")),
            alpha.licences,
        )
    }

    @Test fun aLicenceWithNoEntryShowsItsId() {
        assertEquals(listOf(LicenceText("UNKNOWN", null, null)), libraries.single { it.id == "c:orphan" }.licences)
    }
}
