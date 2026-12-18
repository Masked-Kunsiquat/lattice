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
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
        "Journal" to { LatticeIcons.Journal },
        "JournalFilled" to { LatticeIcons.JournalFilled },
        "People" to { LatticeIcons.People },
        "PeopleFilled" to { LatticeIcons.PeopleFilled },
        "Insights" to { LatticeIcons.Insights },
        "InsightsFilled" to { LatticeIcons.InsightsFilled },
        "Settings" to { LatticeIcons.Settings },
        "SettingsFilled" to { LatticeIcons.SettingsFilled },
    )

    /** A colour or attr reference builds, then crashes on Android at first draw (#123). */
    @Test fun iconFilesArePlain() {
        val files = File("src/commonMain/composeResources/drawable").listFiles().orEmpty().filter { it.extension == "xml" }
        assertEquals(18, files.size)
        for (file in files) {
            val xml = file.readText()
            assertTrue("android:fillColor=\"#000000\"" in xml, file.name)
            assertTrue("?attr" !in xml && "@android:color" !in xml && "android:tint" !in xml, file.name)
        }
        assertTrue("android:autoMirrored=\"true\"" in File(files.first().parentFile, "arrow_back.xml").readText())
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
