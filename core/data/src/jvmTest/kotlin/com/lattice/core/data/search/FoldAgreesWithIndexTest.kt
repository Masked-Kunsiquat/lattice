package com.lattice.core.data.search

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlin.test.Test
import kotlin.test.assertEquals

/** The highlighter's fold must treat each Latin letter the way the index's tokenizer does. */
class FoldAgreesWithIndexTest {
    @Test fun foldAgreesWithUnicode61() {
        val c = BundledSQLiteDriver().open(":memory:")
        try {
            c.execSQL("CREATE VIRTUAL TABLE t USING fts4(x, tokenize=unicode61 \"remove_diacritics=2\")")
            // Latin-1, Extended-A and -B, IPA, Greek, Cyrillic, and Latin Extended Additional (Vietnamese).
            val letters = ((0xC0..0x2AF) + (0x370..0x4FF) + (0x1E00..0x1EFF)).map { it.toChar() }.filter { it.isLetter() }
            letters.forEach { ch -> c.prepare("INSERT INTO t(x) VALUES (?)").use { s -> s.bindText(1, "q${ch}q") ; s.step() } }
            val wrong = mutableListOf<String>()
            // For every letter, the index finds exactly the letters the fold puts with it.
            for (ch in letters) {
                val found = c.prepare("SELECT x FROM t WHERE t MATCH ?").use { s ->
                    s.bindText(1, "\"q${ch}q\"")
                    buildSet { while (s.step()) add(s.getText(0)[1]) }
                }
                val expected = letters.filter { foldForSearch(it) == foldForSearch(ch) }.toSet()
                if (found != expected) wrong += "$ch: index ${found.joinToString("")}, fold ${expected.joinToString("")}"
            }
            assertEquals(emptyList(), wrong)
        } finally {
            c.close()
        }
    }
}
