package com.lattice.features.settings.licences

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.settings.SettingsContent
import com.lattice.features.settings.home.SettingsHomeUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class LicencesContentTest {
    private val libraries = parseLicences(LICENCES_JSON)

    @Test fun theListShowsEachLibraryWithItsLicences() = runComposeUiTest {
        val opened = mutableListOf<String>()
        setContent { LatticeTheme { LicencesContent(LicencesUiState.Loaded(libraries), onOpen = { opened += it }, onBack = {}) } }
        onNodeWithText("Alpha 1.0").assertExists()
        onNodeWithText("Some Terms, Apache 2.0").assertExists()
        // The artifact tells apart libraries with one name (a JetBrains Compose artifact and Google's original).
        onNodeWithText("a:alpha").assertExists()
        onNodeWithText("Alpha 1.0").performClick()
        assertEquals(listOf("a:alpha"), opened)
    }

    @Test fun anUnreadableListSaysSo() = runComposeUiTest {
        setContent { LatticeTheme { LicencesContent(LicencesUiState.Failed, onOpen = {}, onBack = {}) } }
        onNodeWithText("The licences couldn't be read.").assertExists()
    }

    @Test fun aLibraryShowsItsLicenceText() = runComposeUiTest {
        setContent { LatticeTheme { LicenceContent(libraries.single { it.id == "b:zeta" }, onBack = {}) } }
        onNodeWithText("zeta").assertExists()
        onNodeWithText("Apache 2.0").assertExists()
        onNodeWithText("APACHE TEXT").assertExists()
        onNodeWithText("https://zeta.example").assertExists()
    }

    @Test fun termsWithoutTextShowTheirLink() = runComposeUiTest {
        setContent { LatticeTheme { LicenceContent(libraries.single { it.id == "a:alpha" }, onBack = {}) } }
        onNodeWithText("Full terms: https://terms.example").assertExists()
    }

    @Test fun tappingTheTermsOpensTheirLink() = runComposeUiTest {
        val opened = mutableListOf<String>()
        val uris = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        setContent {
            CompositionLocalProvider(LocalUriHandler provides uris) {
                LatticeTheme { LicenceContent(libraries.single { it.id == "a:alpha" }, onBack = {}) }
            }
        }
        onNodeWithText("Full terms: https://terms.example").performClick()
        assertEquals(listOf("https://terms.example"), opened)
    }

    @Test fun settingsOffersTheLicencesOnlyWhereThereAreSome() = runComposeUiTest {
        var withList by mutableStateOf(true)
        var opened = 0
        setContent {
            LatticeTheme {
                SettingsContent(SettingsHomeUiState(LocalDate(2026, 12, 24)), {}, {}, {}, {}, {}, onLicences = if (withList) ({ opened++ }) else null)
            }
        }
        onNodeWithText("Open-source licences").performClick()
        assertEquals(1, opened)
        withList = false
        onNodeWithText("Open-source licences").assertDoesNotExist()
    }
}
