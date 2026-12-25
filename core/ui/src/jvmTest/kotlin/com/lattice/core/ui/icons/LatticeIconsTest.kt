package com.lattice.core.ui.icons

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.components.AddButton
import com.lattice.core.ui.resources.Res
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

@OptIn(ExperimentalTestApi::class)
class LatticeIconsTest {
    private val icons: List<Pair<String, @Composable () -> Painter>> = listOf(
        "Back" to { LatticeIcons.Back },
        "Close" to { LatticeIcons.Close },
        "More" to { LatticeIcons.More },
        "Search" to { LatticeIcons.Search },
        "Edit" to { LatticeIcons.Edit },
        "Add" to { LatticeIcons.Add },
        "Info" to { LatticeIcons.Info },
        "ExpandMore" to { LatticeIcons.ExpandMore },
        "ChevronLeft" to { LatticeIcons.ChevronLeft },
        "ChevronRight" to { LatticeIcons.ChevronRight },
        "FromElsewhere" to { LatticeIcons.FromElsewhere },
        "MoveUp" to { LatticeIcons.MoveUp },
        "MoveDown" to { LatticeIcons.MoveDown },
        "Journal" to { LatticeIcons.Journal },
        "JournalFilled" to { LatticeIcons.JournalFilled },
        "People" to { LatticeIcons.People },
        "PeopleFilled" to { LatticeIcons.PeopleFilled },
        "Insights" to { LatticeIcons.Insights },
        "InsightsFilled" to { LatticeIcons.InsightsFilled },
        "Settings" to { LatticeIcons.Settings },
        "SettingsFilled" to { LatticeIcons.SettingsFilled },
        "Send" to { LatticeIcons.Send },
        "OpenInFull" to { LatticeIcons.OpenInFull },
        "CheckCircle" to { LatticeIcons.CheckCircle },
        "Warning" to { LatticeIcons.Warning },
        "Error" to { LatticeIcons.Error },
        "CircleMinus" to { LatticeIcons.CircleMinus },
        "CirclePlus" to { LatticeIcons.CirclePlus },
        "DragHandle" to { LatticeIcons.DragHandle },
        "Sort" to { LatticeIcons.Sort },
        "InPerson" to { LatticeIcons.InPerson },
        "Call" to { LatticeIcons.Call },
        "Messages" to { LatticeIcons.Messages },
    )

    /** A colour, drawable or attr reference builds, then crashes on Android at first draw (#123). */
    @Test fun iconFilesArePlain() {
        val folder = File("src/commonMain/composeResources/drawable")
        val files = folder.listFiles().orEmpty().filter { it.extension == "xml" }
        assertEquals(33, files.size)
        for (file in files) {
            val xml = file.readText()
            assertTrue("android:fillColor=\"#000000\"" in xml, file.name)
            assertTrue("=\"@" !in xml && "=\"?" !in xml && "android:tint" !in xml, file.name)
        }
        // Right to left, the back arrow and the chevrons point the other way.
        for (name in listOf("arrow_back", "chevron_left", "chevron_right")) {
            assertTrue("android:autoMirrored=\"true\"" in File(folder, "$name.xml").readText(), name)
        }
    }

    /**
     * No control is drawn as a bare symbol (#123): a symbol-only literal in a `Text(` line (`Text("+")`,
     * `Text(if (open) "⌄" else "›")`, `Text(text = "✎")`) or a string resource that starts with one ("↑ Up")
     * is an icon that was missed. Separators, typing prefixes and spacing are allowed.
     */
    @Test fun noControlIsAGlyph() {
        val allowed = setOf("", "·", "@", "#")
        // Whole strings that are values, never controls: the person page's empty tile ("–") and "about zero" (#129).
        val dataValues = setOf("–", "≈ 0")
        // Control symbols are flagged anywhere in a literal or a string, even beside words ("$label ▾"). "×3" (a count) is data.
        val controlGlyphs = listOf("▾", "▸", "▴", "◂", "↑", "↓", "⋮", "‹", "⌄", "✎", "✍", "ℹ", "\uD83D\uDD0D")
        val controlEscapes = listOf("25BE", "25B8", "25B4", "25C2", "2191", "2193", "22EE", "2039", "2304", "270E", "270D", "2139", "D83D\\uDD0D").map {
            "\\u$it"
        }
        fun isControl(s: String) = controlGlyphs.any { it in s } || controlEscapes.any { s.contains(it, ignoreCase = true) }
        val literal = Regex(""""((?:[^"\\]|\\.){1,12})"""")
        val root = File("../..")
        val sep = File.separator
        val all = listOf("features", "core", "shared", "app").flatMap { File(root, it).walk().toList() }.filter { "${sep}build$sep" !in it.path }
        val code = all.filter { f -> f.extension == "kt" && listOf("commonMain", "androidMain", "main").any { "${sep}src$sep$it$sep" in f.path } }
        val strings = all.filter { it.name == "strings.xml" && "${sep}values$sep" in it.path }
        assertTrue(code.size > 50 && strings.size >= 6, "found ${code.size} sources, ${strings.size} string files")
        val anyLiteral = Regex("""\"((?:[^"\\]|\\.)*)\"""")
        val inCode = code.flatMap { file ->
            file.readLines().withIndex().flatMap { (i, line) ->
                val at = line.indexOf("Text(")
                val bare = if (at < 0) {
                    emptySequence()
                } else {
                    literal.findAll(line.substring(at)).map { it.groupValues[1] }
                        .filter { s -> s.trim() !in allowed && ("\\u" in s || s.none { it.isLetterOrDigit() }) }
                }
                val anywhere = anyLiteral.findAll(line).map { it.groupValues[1] }.filter(::isControl)
                (bare + anywhere).distinct().map { "${file.name}:${i + 1} $it" }.toList()
            }
        }
        val inStrings = strings.flatMap { file ->
            Regex("""<(?:string|item)[^>]*>([^<]*)<""").findAll(file.readText()).map { it.groupValues[1].trim() }
                .filter { it !in dataValues }
                .filter { Regex("""^[^\w\s"%\\]{1,2}(\s|$)""").containsMatchIn(it) || isControl(it) }
                .map { "${file.parentFile.parentFile.parentFile.parentFile.parentFile.name}/strings.xml $it" }.toList()
        }
        assertEquals(emptyList(), inCode + inStrings)
    }

    /** Apache 2.0 4(a): the licence travels with the icons, as a Compose resource packaged into the APK. */
    @Test fun theIconLicenceShipsAsAResource() = runBlocking {
        val text = Res.readBytes("files/licenses/material-symbols-LICENSE.txt").decodeToString()
        assertTrue(text.contains("Apache License") && text.contains("Version 2.0, January 2004") && text.contains("END OF TERMS AND CONDITIONS"))
    }

    @Test fun everyIconDraws() = runComposeUiTest {
        setContent { Column { icons.forEach { (name, painter) -> Icon(painter(), contentDescription = name) } } }
        icons.forEach { (name, _) -> onNodeWithContentDescription(name).assertExists() }
    }

    @Test fun addButtonShowsItsTextAndClicks() = runComposeUiTest {
        var clicks = 0
        setContent { AddButton("Add tracker", onClick = { clicks++ }) }
        onNodeWithText("Add tracker").performClick()
        assertEquals(1, clicks)
        assertEquals(0, onAllNodesWithText("+", substring = true).fetchSemanticsNodes().size)
    }
}
