package com.lattice.features.settings.licenses

import kotlin.test.Test
import kotlin.test.assertEquals

class LicenseDataTest {
    private val libraries = parseLicenses(LICENSES_JSON)

    @Test fun librariesAreSortedByNameIgnoringCase() {
        assertEquals(listOf("Alpha", "Orphan", "zeta"), libraries.map { it.name })
    }

    @Test fun aLibraryCarriesItsVersionWebsiteAndLicenseText() {
        val zeta = libraries.single { it.id == "b:zeta" }
        assertEquals("2.0", zeta.version)
        assertEquals("https://zeta.example", zeta.website)
        assertEquals(listOf(LicenseText("Apache 2.0", "https://apache.example", "APACHE TEXT")), zeta.licenses)
    }

    @Test fun termsWithoutTextKeepTheirLinkAndOrder() {
        val alpha = libraries.single { it.id == "a:alpha" }
        assertEquals(
            listOf(LicenseText("Some Terms", "https://terms.example", null), LicenseText("Apache 2.0", "https://apache.example", "APACHE TEXT")),
            alpha.licenses,
        )
    }

    @Test fun aLicenseWithNoEntryShowsItsId() {
        assertEquals(listOf(LicenseText("UNKNOWN", null, null)), libraries.single { it.id == "c:orphan" }.licenses)
    }
}
