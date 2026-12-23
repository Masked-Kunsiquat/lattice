package com.lattice.core.ui.text

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import com.lattice.core.data.tokens.TokenKind
import com.lattice.core.data.tokens.renderTokens
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.core.ui.theme.tokenColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class TokenTextTest {
    @Test fun tokenTextColoursTokensAndMarks() = runComposeUiTest {
        var marked: AnnotatedString? = null
        var plain: AnnotatedString? = null
        var personColor = Color.Unspecified
        setContent {
            LatticeTheme {
                val rendered = renderTokens("Coffee with @sam", mapOf("sam" to "Sam Lee"))
                plain = tokenText(rendered)
                marked = tokenText(rendered.text, rendered.tokens, listOf(0..5))
                personColor = tokenColor(TokenKind.PERSON)
            }
        }
        val text = plain!!.text
        val start = text.indexOf("Sam Lee")
        val person = plain!!.spanStyles.single { it.start == start && it.end == start + "Sam Lee".length }
        assertEquals(personColor, person.item.color)
        val bold = marked!!.spanStyles.single { it.start == 0 && it.end == 6 }
        assertEquals(FontWeight.Bold, bold.item.fontWeight)
        assertTrue(plain!!.spanStyles.none { it.item.fontWeight == FontWeight.Bold })
    }
}
