package com.lattice.core.data.daylio

import com.lattice.core.data.daylio.DaylioFixtures.bytes
import com.lattice.core.data.daylio.DaylioFixtures.document
import com.lattice.core.data.daylio.DaylioFixtures.entry
import com.lattice.core.data.daylio.DaylioFixtures.jsonOf
import com.lattice.core.data.mood.Face
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject

class DaylioCodecTest {

    @Test
    fun decodesPlainAndBase64Json() {
        val doc = document()
        assertEquals(doc, DaylioCodec.decode(bytes(doc)))
        assertEquals(doc, DaylioCodec.decode(bytes(doc, base64 = true)))
    }

    @Test
    fun localDateUsesTheEntrysOwnOffset() {
        // 2022-03-15T03:30Z, five hours behind UTC: still the 14th where it was written.
        val e = entry(1, 1_647_315_000_000L, offset = -5 * 3_600_000L)
        assertEquals(LocalDate(2022, 3, 14), e.localDate)
        assertEquals(3, e.month + 1)
        assertEquals(14, e.day)
    }

    @Test
    fun moodGroupsMapToFaces() {
        val faces = (1..5).map { DaylioMood(it.toLong(), it).face() }
        assertEquals(listOf(Face.GREAT, Face.GOOD, Face.MEH, Face.BAD, Face.AWFUL), faces)
        val e = assertFailsWith<DaylioFormatException> { DaylioMood(6, 6).face() }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }

    @Test
    fun refusesBrokenReferences() {
        val base = entry(1, 1_650_000_000_000L)
        listOf(
            document(entries = listOf(base.copy(mood = 99))),
            document(entries = listOf(base.copy(tags = listOf(99)))),
            document(entries = listOf(base.copy(assets = listOf(99)))),
            document(tags = DaylioFixtures.tags + DaylioTag(13, "x", groupId = 99, order = 1, state = 0)),
        ).forEach { doc ->
            val e = assertFailsWith<DaylioFormatException> { DaylioCodec.decode(bytes(doc)) }
            assertEquals(DaylioProblem.DAMAGED, e.problem)
        }
    }

    @Test
    fun refusesMissingRequiredField() {
        val obj = JsonObject(jsonOf(document()).filterKeys { it != "dayEntries" })
        val e = assertFailsWith<DaylioFormatException> { DaylioCodec.decode(bytes(obj)) }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }

    @Test
    fun refusesNonJson() {
        val e = assertFailsWith<DaylioFormatException> { DaylioCodec.decode(byteArrayOf(1, 2, 3, -4, 5)) }
        assertEquals(DaylioProblem.NOT_A_BACKUP, e.problem)
    }

    @Test
    fun ignoresUnknownKeys() {
        val obj = JsonObject(jsonOf(document()) + ("goals" to JsonObject(emptyMap())))
        assertEquals(document(), DaylioCodec.decode(bytes(obj)))
    }

    @Test
    fun stateZeroIsActive() {
        assertFalse(DaylioTag(1, "a", 1, 1, state = 0).archived)
        assertTrue(DaylioTag(1, "a", 1, 1, state = 1).archived)
    }

    /** The screen goes back to choosing a file for these, and keeps the mapping for the rest. */
    @Test fun everyFileProblemSaysSo() {
        assertEquals(
            setOf(DaylioProblem.NOT_A_BACKUP, DaylioProblem.DAMAGED, DaylioProblem.ALREADY_IMPORTED, DaylioProblem.TOO_MUCH_PHOTO_DATA),
            DaylioProblem.entries.filter { it.aboutTheFile }.toSet(),
        )
    }
}
