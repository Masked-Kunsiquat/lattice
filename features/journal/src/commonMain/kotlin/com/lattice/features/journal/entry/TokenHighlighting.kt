package com.lattice.features.journal.entry

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.buildAnnotatedString
import com.lattice.core.data.tokens.TokenKind
import com.lattice.core.data.tokens.TokenParser
import com.lattice.core.data.tokens.TokenSpan

/** The token ranges in [text], using exactly the parser's rules. */
fun tokenSpans(text: String): List<TokenSpan> = TokenParser.scan(text)

/** Colours the tokens of [text]; the characters (and so the offsets) are unchanged. */
internal fun highlightTokens(text: String, colors: (TokenKind) -> Color): AnnotatedString =
    buildAnnotatedString {
        append(text)
        tokenSpans(text).forEach {
            addStyle(SpanStyle(color = colors(it.kind), fontWeight = FontWeight.Medium), it.start, it.endExclusive)
        }
    }

/** The theme colour for each token kind, shared by the editor and the read view. */
@Composable
internal fun rememberTokenColors(): (TokenKind) -> Color {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        { kind: TokenKind ->
            when (kind) {
                TokenKind.PERSON -> scheme.primary
                TokenKind.TRACKER -> scheme.tertiary
                TokenKind.CONTEXT -> scheme.secondary
                TokenKind.PLACE -> scheme.error
            }
        }
    }
}

@Composable
internal fun rememberTokenTransformation(): VisualTransformation {
    val colors = rememberTokenColors()
    return remember(colors) {
        VisualTransformation { TransformedText(highlightTokens(it.text, colors), OffsetMapping.Identity) }
    }
}
