package com.lattice.features.insights

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** The spec's anti-goal: no copy says or implies "causes" (#58). Only the footnote may name the word, to deny it. */
class CopyTest {
    @Test fun noCopySaysCauses() {
        val xml = File("src/commonMain/composeResources/values/strings.xml").readText()
        val strings = Regex("""<(string|item)( name="([a-z_0-9]+)")?[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).map { it.groupValues[3] to it.groupValues[4].lowercase() }.toList()
        assertTrue(strings.size > 30, "read the strings file")
        for ((name, text) in strings) {
            for (word in listOf("makes you", "make you", "drains", "boosts", "because")) assertTrue(word !in text, "$name says \"$word\"")
            if (name != "insights_footnote") assertTrue("cause" !in text, "$name says \"cause\"")
        }
    }
}
