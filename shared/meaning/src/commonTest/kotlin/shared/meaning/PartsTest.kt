package shared.meaning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PartsTest {
    private fun parts(text: String, most: Int) = partsOf(text, most).map { text.substring(it) }

    @Test fun aShortTextIsOnePart() {
        assertEquals(listOf("Tea with Mira. Then home."), parts("  Tea with Mira. Then home.\n", 40))
    }

    @Test fun aPartEndsWithASentence() {
        assertEquals(listOf("One two three. Four five.", "Six seven eight."), parts("One two three. Four five. Six seven eight.", 6))
        assertEquals(listOf("No period", "here either"), parts("No period\nhere either", 3))
    }

    @Test fun aLongSentenceIsCutBetweenWords() {
        assertEquals(listOf("a b c", "d e f", "g"), parts("a b c d e f g", 3))
        assertEquals(listOf("x", "a b c", "d. y"), parts("x. a b c d. y".replaceFirst("x.", "x\n"), 3))
    }

    @Test fun aPeriodInsideAWordEndsNothing() {
        assertEquals(listOf("Ran 5.2 km"), parts("Ran 5.2 km", 3))
    }

    @Test fun nothingToReadHasNoParts() {
        listOf("", "  \n ", "...", "🙂 !").forEach { assertEquals(emptyList(), partsOf(it), it) }
    }

    @Test fun aWholeBookIsCutOff() {
        assertEquals(MOST_PARTS, partsOf("word ".repeat(MOST_PARTS * 3 + 1), 3).size)
    }

    @Test fun everyWordIsInExactlyOnePart() {
        val text = (1..500).joinToString(" ") { if (it % 17 == 0) "w$it." else "w$it" }
        val parts = parts(text, 40)
        assertEquals(text, parts.joinToString(" "))
        assertTrue(parts.all { it.split(" ").size <= 40 })
    }
}
