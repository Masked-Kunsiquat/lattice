package com.lattice.features.journal.entry

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.SpanStyle
import com.lattice.core.data.tokens.TokenKind
import com.lattice.core.data.tokens.TokenParser
import com.lattice.core.data.tokens.TokenSpan
import com.lattice.core.ui.theme.tokenColor

/** The token ranges in [text], using exactly the parser's rules. */
fun tokenSpans(text: String): List<TokenSpan> = TokenParser.scan(text)

/**
 * Colors the entry form's tokens as they are typed, each as it will show in the timeline ([tokenColor]).
 * The text, and so the cursor, is unchanged.
 */
@Composable
internal fun rememberTokenHighlighting(): OutputTransformation {
    val colors = TokenKind.entries.associateWith { tokenColor(it) }
    return remember(colors) {
        OutputTransformation {
            tokenSpans(asCharSequence().toString()).forEach { addStyle(SpanStyle(color = colors.getValue(it.kind)), it.start, it.endExclusive) }
        }
    }
}
