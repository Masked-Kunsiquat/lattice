package com.lattice.features.settings.licenses

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.licenses_failed
import com.lattice.features.settings.resources.licenses_full_terms
import com.lattice.features.settings.resources.licenses_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Settings → Open-source licenses (#134): every library the app is built with, newest build's list. */
@Composable
fun LicensesScreen(onOpen: (String) -> Unit, onBack: () -> Unit, viewModel: LicensesViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsState()
    LicensesContent(state, onOpen, onBack)
}

/** One library's license texts. */
@Composable
fun LicenseScreen(id: String, onBack: () -> Unit, viewModel: LicensesViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsState()
    when (val s = state) {
        is LicensesUiState.Loaded -> LicenseContent(s.libraries.firstOrNull { it.id == id }, onBack)

        // The list screen already read it, so this is brief; a failure shows the list screen's message.
        else -> LicensesContent(s, onOpen = {}, onBack = onBack)
    }
}

@Composable
internal fun LicensesContent(state: LicensesUiState, onOpen: (String) -> Unit, onBack: () -> Unit) {
    SubPageScaffold(title = stringResource(Res.string.licenses_title), onBack = onBack) { padding ->
        val inner = Modifier.fillMaxSize().padding(padding)
        when (state) {
            LicensesUiState.Loading -> Column(inner.padding(Spacing.screen)) { CircularProgressIndicator() }

            LicensesUiState.Failed -> Column(inner.padding(Spacing.screen)) { EmptyState(stringResource(Res.string.licenses_failed)) }

            // Spaced rows, no dividers (#168), as the rest of Settings.
            is LicensesUiState.Loaded -> LazyColumn(inner, verticalArrangement = Arrangement.spacedBy(Spacing.item)) {
                items(state.libraries, key = { it.id }) { lib ->
                    Column(Modifier.fillMaxWidth().clickable { onOpen(lib.id) }.padding(horizontal = Spacing.screen, vertical = Spacing.item)) {
                        Text(listOfNotNull(lib.name, lib.version).joinToString(" "), style = MaterialTheme.typography.titleMedium)
                        Text(
                            lib.licenses.joinToString(", ") { it.name },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Tells apart libraries that share a name (a JetBrains Compose artifact and Google's original).
                        Text(lib.id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LicenseContent(library: OpenSourceLibrary?, onBack: () -> Unit) {
    SubPageScaffold(title = library?.name.orEmpty(), onBack = onBack) { padding ->
        if (library == null) return@SubPageScaffold
        SelectionContainer(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(Spacing.screen)) {
                library.version?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                library.website?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                library.licenses.forEach { license ->
                    Text(license.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Spacing.screen, bottom = Spacing.tight))
                    when {
                        license.text != null -> Text(license.text, style = MaterialTheme.typography.bodySmall)
                        license.url != null -> TermsLink(stringResource(Res.string.licenses_full_terms, license.url), license.url)
                    }
                }
            }
        }
    }
}

/** Terms with no bundled text: the whole line opens [url] (the platform's handler: a browser). */
@Composable
private fun TermsLink(text: String, url: String) {
    val link = LinkAnnotation.Url(
        url,
        TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)),
    )
    Text(buildAnnotatedString { withLink(link) { append(text) } }, style = MaterialTheme.typography.bodyMedium)
}
