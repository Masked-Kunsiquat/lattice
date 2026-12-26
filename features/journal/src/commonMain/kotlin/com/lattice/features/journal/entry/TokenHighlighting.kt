package com.lattice.features.journal.entry

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.lattice.core.data.tokens.TokenKind
import com.lattice.core.data.tokens.TokenParser
import com.lattice.core.data.tokens.TokenSpan

/** The token ranges in [text], using exactly the parser's rules. */
fun tokenSpans(text: String): List<TokenSpan> = TokenParser.scan(text)

/** The style of each token in [text], by its range: the entry form and the read view share them. */
internal fun tokenStyles(text: String, colors: (TokenKind) -> Color): List<AnnotatedString.Range<SpanStyle>> =
    tokenSpans(text).map {
        AnnotatedString.Range(SpanStyle(color = colors(it.kind), fontWeight = FontWeight.Medium), it.start, it.endExclusive)
    }

/** Colours the tokens of [text]; the characters (and so the offsets) are unchanged. */
internal fun highlightTokens(text: String, colors: (TokenKind) -> Color): AnnotatedString =
    buildAnnotatedString {
        append(text)
        tokenStyles(text, colors).forEach { addStyle(it.item, it.start, it.end) }
    }

/** The theme color for each token kind, shared by the entry form and the read view. */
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

/** Colors the entry form's tokens as they are shown; the text, and so the cursor, is unchanged. */
@Composable
internal fun rememberTokenHighlighting(): OutputTransformation {
    val colors = rememberTokenColors()
    return remember(colors) {
        OutputTransformation {
            tokenStyles(asCharSequence().toString(), colors).forEach { addStyle(it.item, it.start, it.end) }
        }
    }
}
