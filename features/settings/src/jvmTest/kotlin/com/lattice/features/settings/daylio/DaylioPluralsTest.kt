package com.lattice.features.settings.daylio

import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.daylio_adding_photos
import com.lattice.features.settings.resources.daylio_attachments_text
import com.lattice.features.settings.resources.daylio_entries
import com.lattice.features.settings.resources.daylio_others
import com.lattice.features.settings.resources.daylio_photos
import com.lattice.features.settings.resources.daylio_save_attachments
import kotlin.test.Test
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.pluralStringResource

/** The Daylio screen's counted text picks the singular for 1 and the plural otherwise. */
@OptIn(ExperimentalTestApi::class)
class DaylioPluralsTest {
    private fun shows(plural: PluralStringResource, count: Int, text: String) = runComposeUiTest {
        setContent { Text(pluralStringResource(plural, count, count)) }
        onNodeWithText(text).assertExists()
    }

    @Test fun entries() {
        shows(Res.plurals.daylio_entries, 1, "1 entry")
        shows(Res.plurals.daylio_entries, 52, "52 entries")
    }

    @Test fun photos() {
        shows(Res.plurals.daylio_photos, 1, "1 photo")
        shows(Res.plurals.daylio_photos, 0, "0 photos")
    }

    @Test fun otherAttachments() {
        shows(Res.plurals.daylio_save_attachments, 1, "Save 1 other attachment…")
        shows(Res.plurals.daylio_save_attachments, 3, "Save 3 other attachments…")
        shows(
            Res.plurals.daylio_attachments_text,
            1,
            "The backup also holds 1 other attachment (a video or audio clip, for example). Lattice can save it to a folder you choose, unencrypted. Nothing is saved unless you pick a folder.",
        )
        shows(
            Res.plurals.daylio_attachments_text,
            2,
            "The backup also holds 2 other attachments (a video or audio clip, for example). Lattice can save them to a folder you choose, unencrypted. Nothing is saved unless you pick a folder.",
        )
    }

    @Test fun otherCountInTheSummary() {
        shows(Res.plurals.daylio_others, 1, "1 other")
        shows(Res.plurals.daylio_others, 4, "4 other")
    }

    @Test fun photoProgressCountsTheTotal() = runComposeUiTest {
        setContent { Text(pluralStringResource(Res.plurals.daylio_adding_photos, 12, 3, 12)) }
        onNodeWithText("Adding photos: 3 of 12").assertExists()
    }
}
