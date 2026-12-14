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
            // Latin-1, Extended-A and -B, IPA, and Extended Additional (Vietnamese).
            val letters = ((0xC0..0x2AF) + (0x1E00..0x1EFF)).map { it.toChar() }.filter { it.isLetter() }
            letters.forEach { ch -> c.prepare("INSERT INTO t(x) VALUES (?)").use { s -> s.bindText(1, "q${ch}q"); s.step() } }
            fun matches(word: String): Set<String> =
                c.prepare("SELECT x FROM t WHERE t MATCH ?").use { s -> s.bindText(1, "\"$word\""); buildSet { while (s.step()) add(s.getText(0)) } }
            val wrong = mutableListOf<String>()
            for (ch in letters) {
                val folded = foldForSearch(ch)
                // The index finds the letter's word by its folded form...
                if ("q${ch}q" !in matches("q${folded}q")) wrong += "$ch→$folded not found"
                // ...and a letter left as it is does not stand for a plain letter in the index.
                if (folded.code > 0x7F) for (a in 'a'..'z') if ("q${ch}q" in matches("q${a}q")) wrong += "$ch is $a in the index"
            }
            assertEquals(emptyList(), wrong)
        } finally {
            c.close()
        }
    }
}
