package com.lattice.core.ui.components.face

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** No screen draws a mood emoji itself: every face goes through [MoodFace], so a style change reaches it (#132). */
class NoLooseMoodEmojiTest {
    @Test fun noMoodEmojiOutsideTheEmojiStyle() {
        // 1F623, 1F641, 1F610, 1F642, 1F604: as characters, or as the surrogate pairs a \u escape spells.
        val emoji = listOf(0x1F623, 0x1F641, 0x1F610, 0x1F642, 0x1F604)
        val characters = emoji.map { String(Character.toChars(it)) }
        val escapes = emoji.map { cp ->
            val pair = Character.toChars(cp)
            "\\u%04X\\u%04X".format(pair[0].code, pair[1].code)
        }
        val root = File("../..")
        val sep = File.separator
        val all = listOf("features", "core", "shared", "app").flatMap { File(root, it).walk().toList() }.filter { "${sep}build$sep" !in it.path }
        val sources = all.filter { f ->
            val shippedCode = f.extension == "kt" && listOf("commonMain", "androidMain", "main").any { "${sep}src$sep$it$sep" in f.path }
            shippedCode || (f.name == "strings.xml" && "${sep}values$sep" in f.path)
        }
        assertTrue(sources.size > 50, "found ${sources.size} sources")
        val loose = sources.filter { it.name != "EmojiFace.kt" }.flatMap { file ->
            file.readLines().withIndex().filter { (_, line) ->
                characters.any { it in line } || escapes.any { line.contains(it, ignoreCase = true) }
            }.map { (i, _) -> "${file.name}:${i + 1}" }
        }
        assertEquals(emptyList(), loose)
    }
}
