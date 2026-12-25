package com.lattice.core.data.search

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The highlighter and the search terms split and fold text exactly as the index's tokenizer does,
 * checked for every code point against the bundled driver: `a<c>b` must give the same tokens.
 */
class IndexCharsAgreeTest {
    @Test fun everyCodePointAgreesWithUnicode61() {
        val c = BundledSQLiteDriver().open(":memory:")
        try {
            c.execSQL("CREATE VIRTUAL TABLE tok USING fts3tokenize(unicode61, \"remove_diacritics=2\")")
            val wrong = mutableListOf<String>()
            c.prepare("SELECT token FROM tok WHERE input = ?").use { s ->
                for (cp in 1..0x10FFFF) {
                    if (cp in 0xD800..0xDFFF) continue
                    val text = "a" + codePointString(cp) + "b"
                    s.bindText(1, text)
                    val index = buildList { while (s.step()) add(s.getText(0)) }
                    s.reset()
                    val ours = indexWords(text)
                    if (index != ours && wrong.size < 40) wrong += "U+${cp.toString(16)}: index $index, ours $ours"
                }
            }
            assertEquals(emptyList(), wrong)
        } finally {
            c.close()
        }
    }

    private fun codePointString(cp: Int): String =
        if (cp < 0x10000) {
            cp.toChar().toString()
        } else {
            charArrayOf((0xD800 + ((cp - 0x10000) shr 10)).toChar(), (0xDC00 + ((cp - 0x10000) and 0x3FF)).toChar()).concatToString()
        }
}
