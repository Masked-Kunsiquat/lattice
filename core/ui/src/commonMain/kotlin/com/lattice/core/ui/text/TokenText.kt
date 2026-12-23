package com.lattice.core.ui.text

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.lattice.core.data.tokens.RenderedText
import com.lattice.core.data.tokens.RenderedToken
import com.lattice.core.data.tokens.TokenKind
import com.lattice.core.ui.theme.tokenColor

/**
 * [text] (already rendered, see core/data `renderTokens`) with each token in its own colour and each
 * of [marks] (inclusive ranges, search matches) styled over it: the timeline's rows and the read view
 * share this look (#164). A match takes the colour made for its background, over a token's colour too
 * (amber on amber is unreadable).
 */
@Composable
fun tokenText(text: String, tokens: List<RenderedToken>, marks: List<IntRange> = emptyList()): AnnotatedString {
    val colors = TokenKind.entries.associateWith { tokenColor(it) }
    val mark = SpanStyle(
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        fontWeight = FontWeight.Bold,
        background = MaterialTheme.colorScheme.primaryContainer,
    )
    return buildAnnotatedString {
        append(text)
        tokens.forEach { addStyle(SpanStyle(color = colors.getValue(it.kind)), it.range.first, it.range.last + 1) }
        marks.forEach { addStyle(mark, it.first, it.last + 1) }
    }
}

@Composable
fun tokenText(rendered: RenderedText): AnnotatedString = tokenText(rendered.text, rendered.tokens)
