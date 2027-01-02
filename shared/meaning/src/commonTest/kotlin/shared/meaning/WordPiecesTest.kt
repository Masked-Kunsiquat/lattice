package shared.meaning

import kotlin.test.Test
import kotlin.test.assertEquals

class WordPiecesTest {
    private val list = listOf("[PAD]", "[UNK]", "[CLS]", "[SEP]", "burn", "##ed", "out", "cafe", "'", "t", "don", "!", "$", "5", "東")
    private val pieces = WordPieces(list)

    private fun read(text: String, most: Int = 256) = pieces.of(text, most).map { list[it.toInt()] }

    @Test fun wordsBecomeTheirLongestKnownPieces() {
        assertEquals(listOf("[CLS]", "burn", "##ed", "out", "[SEP]"), read("Burned OUT"))
    }

    @Test fun accentsGoAndMarksStandAlone() {
        assertEquals(listOf("[CLS]", "cafe", "!", "[SEP]"), read("Café!"))
        assertEquals(listOf("[CLS]", "don", "'", "t", "$", "5", "[SEP]"), read("don't $5"))
    }

    @Test fun aWordWithAnUnknownPartIsUnknown() {
        assertEquals(listOf("[CLS]", "[UNK]", "out", "[SEP]"), read("burnx out"))
        assertEquals(listOf("[CLS]", "[UNK]", "[SEP]"), read("burn".repeat(40)))
    }

    @Test fun anIdeographIsAWordOfItsOwn() {
        assertEquals(listOf("[CLS]", "東", "[UNK]", "out", "[SEP]"), read("東雨out"))
    }

    @Test fun aLongTextIsCutAndStillEnds() {
        assertEquals(listOf("[CLS]", "burn", "[SEP]"), read("burned out", 3))
        assertEquals(listOf("[CLS]", "[SEP]"), read("", 3))
    }
}
