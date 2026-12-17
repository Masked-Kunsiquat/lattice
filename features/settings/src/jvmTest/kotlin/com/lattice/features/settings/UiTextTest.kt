package com.lattice.features.settings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.resolve
import com.lattice.core.ui.text.text
import com.lattice.core.ui.text.uiPlural
import com.lattice.core.ui.text.uiText
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.daylio_adding_photos
import com.lattice.features.settings.resources.data_entries_count
import com.lattice.features.settings.resources.data_folder
import com.lattice.features.settings.resources.reminders_paused_until
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** core/ui's [UiText], checked here because core/ui has no strings with arguments or plurals of its own. */
@OptIn(ExperimentalTestApi::class)
class UiTextTest {
    @Test fun resolvesAResourceWithArgs() = runBlocking {
        assertEquals("Folder: Backups", uiText(Res.string.data_folder, "Backups").resolve())
    }

    @Test fun resolvesNestedArgsFirst() = runBlocking {
        val inner = uiPlural(Res.plurals.daylio_adding_photos, 3, 2, 3)
        assertEquals("Paused until Adding photos: 2 of 3", uiText(Res.string.reminders_paused_until, inner).resolve())
    }

    @Test fun pluralKeepsItsCount() = runBlocking {
        assertEquals("Adding photos: 1 of 1", uiPlural(Res.plurals.daylio_adding_photos, 1, 1, 1).resolve())
        assertEquals("Adding photos: 4 of 7", uiPlural(Res.plurals.daylio_adding_photos, 7, 4, 7).resolve())
    }

    @Test fun rawIsVerbatim() = runBlocking {
        assertEquals("disk I/O error (code 10)", UiText.Raw("disk I/O error (code 10)").resolve())
    }

    @Test fun composableMatchesSuspend() {
        val message = uiText(Res.string.reminders_paused_until, UiText.Raw("Dec 20"))
        var shown = ""
        runComposeUiTest {
            setContent { shown = message.text() }
            waitForIdle()
        }
        assertEquals(runBlocking { message.resolve() }, shown)
    }

    /** CR #115: english() reads English whatever the machine's language (zh puts 1 in "other"). */
    @Test fun englishIgnoresTheHostLocale() {
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.CHINESE)
            assertEquals("1 entry", uiPlural(Res.plurals.data_entries_count, 1, 1).english())
            assertEquals(java.util.Locale.CHINESE, java.util.Locale.getDefault())
        } finally {
            java.util.Locale.setDefault(before)
        }
    }
}
