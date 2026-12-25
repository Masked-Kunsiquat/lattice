package com.lattice.features.journal.entry.read

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.model.PersonRef
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.model.TrackerUse
import com.lattice.core.data.mood.Mood
import com.lattice.core.ui.text.loggedWhen
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalTestApi::class)
class EntryContentTest {
    private val notes = DetailCategory(1, "Notes", "notes", 0, false)
    private val likes = DetailCategory(2, "Likes", "likes", 1, false)
    private val sam = PersonSummary(7, "Sam", "sam", null)
    private val zoe = PersonSummary(8, "Zoe", "zoe", null)
    private val alex = PersonSummary(9, "Alex", "alex", null)

    private val state = EntryUiState(
        loaded = true,
        entry = TimelineItem(
            id = 42,
            kind = EntryKind.ENTRY,
            occurredAt = Instant.parse("2026-12-04T09:05:00Z"),
            localDate = LocalDate(2026, 12, 4),
            mood = Mood(0.8, null),
            text = "Lunch with @zoe. She starts a new job Monday!",
            trackers = emptyList(),
            withPeople = listOf(PersonRef(7, "Sam")),
            mentioned = listOf(PersonRef(8, "Zoe")),
        ),
        sentences = listOf("Lunch with @zoe.", "She starts a new job Monday!"),
        zone = TimeZone.UTC,
        names = mapOf("zoe" to "Zoe"),
        today = LocalDate(2026, 12, 22),
        people = listOf(sam, zoe, alex),
        categories = listOf(notes, likes),
    )

    private class Recorded {
        val edits = mutableListOf<Unit>()
        val people = mutableListOf<Long>()
        val saves = mutableListOf<Triple<Long, SaveTarget, String>>()
        val sentences = mutableListOf<String>()
    }

    private var saveSucceeds = true

    private fun ComposeUiTest.show(s: EntryUiState = state): Recorded {
        val r = Recorded()
        setContent {
            LatticeTheme {
                EntryContent(
                    state = s,
                    onBack = {},
                    onEdit = { r.edits += Unit },
                    onOpenPerson = { r.people += it },
                    onSaveTo = { sentence, person, target, text, done ->
                        r.sentences += sentence
                        r.saves += Triple(person, target, text)
                        done(saveSucceeds)
                    },
                    onFindDetails = {},
                    onMessageShown = {},
                )
            }
        }
        return r
    }

    private fun ComposeUiTest.openSaveTo(sentence: Int) {
        onNodeWithTag("sentence-$sentence").performTouchInput { longClick() }
        waitForIdle()
        onNodeWithText("Save to…").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("save-to-text")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun readViewShowsSentencesAndPeople() = runComposeUiTest {
        val r = show()
        onNodeWithText("Lunch with Zoe.").assertExists()
        onNodeWithText("@zoe", substring = true).assertDoesNotExist()
        onNodeWithText("She starts a new job Monday!").assertExists()
        onNodeWithText("Entry · Fri 4 Dec, 09:05").assertExists()
        onNodeWithTag("person-with-7").assertExists()
        onNodeWithTag("person-mentioned-8").performClick()
        waitForIdle()
        assertEquals(listOf(8L), r.people)
        // Suggestions are off (the default): no Find details.
        onNodeWithText("Find details").assertDoesNotExist()
    }

    private fun entryOf(
        text: String = "Hi.",
        mood: Mood? = Mood(0.8, null),
        trackers: List<TrackerUse> = emptyList(),
        withPeople: List<PersonRef> = emptyList(),
        mentioned: List<PersonRef> = emptyList(),
    ) = state.copy(
        entry = state.entry!!.copy(text = text, mood = mood, trackers = trackers, withPeople = withPeople, mentioned = mentioned),
        sentences = listOf(text),
    )

    @Test fun noRawTokenIsShown() = runComposeUiTest {
        show(entryOf("Had #coffee(2) at ~the_market with @ghost.").copy(names = emptyMap()))
        onNodeWithText("Had coffee 2 at the market with ghost.").assertExists()
        listOf("#", "~", "@", "(2)").forEach { onNodeWithText(it, substring = true).assertDoesNotExist() }
    }

    @Test fun headerShowsMoodWordAndEnergy() = runComposeUiTest {
        show(entryOf(mood = Mood(0.5, 1.0)))
        onNodeWithText("Good · High energy").assertExists()
    }

    @Test fun headerWordsLowAndOkEnergy() = runComposeUiTest {
        var state by mutableStateOf(entryOf(mood = Mood(-0.5, -1.0)))
        setContent {
            LatticeTheme {
                EntryContent(state = state, onBack = {
                }, onEdit = {}, onOpenPerson = {}, onSaveTo = { _, _, _, _, _ -> }, onFindDetails = {}, onMessageShown = {})
            }
        }
        onNodeWithText("Bad · Low energy").assertExists()
        state = entryOf(mood = Mood(0.0, 0.0))
        waitForIdle()
        onNodeWithText("Meh · OK energy").assertExists()
    }

    @Test fun noMoodShowsNoMoodSet() = runComposeUiTest {
        show(entryOf(mood = null))
        onNodeWithText("No mood set").assertExists()
        onNodeWithText("energy", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test fun titleIsTheDayPart() = runComposeUiTest {
        var expected = ""
        setContent {
            expected = loggedWhen(LocalDateTime(2026, 12, 4, 9, 5), LocalDate(2026, 12, 22))
            LatticeTheme {
                EntryContent(state = state, onBack = {
                }, onEdit = {}, onOpenPerson = {}, onSaveTo = { _, _, _, _, _ -> }, onFindDetails = {}, onMessageShown = {})
            }
        }
        onNodeWithText(expected).assertExists()
    }

    @Test fun onlyTappedTrackersBecomePills() = runComposeUiTest {
        show(
            entryOf(
                trackers = listOf(
                    TrackerUse(1, "sleep", "😴", 7.5, EventSource.TAP),
                    TrackerUse(2, "coffee", "☕", null, EventSource.TEXT),
                ),
            ),
        )
        onNodeWithText("😴 sleep 7.5").assertExists()
        onNodeWithText("☕ coffee").assertDoesNotExist()
    }

    @Test fun peopleCardShowsModesAndListsSomeoneOnce() = runComposeUiTest {
        val r = show(
            entryOf(
                withPeople = listOf(PersonRef(7, "Sam"), PersonRef(9, "Alex")),
                mentioned = listOf(PersonRef(7, "Sam"), PersonRef(8, "Zoe")),
            ).copy(contactModes = mapOf(7L to ContactMode.CALL)),
        )
        onNodeWithText("with · call").assertExists()
        onNodeWithText("with").assertExists()
        onNodeWithText("mentioned").assertExists()
        onNodeWithTag("person-mentioned-7").assertDoesNotExist()
        onNodeWithTag("person-with-9").performClick()
        waitForIdle()
        assertEquals(listOf(9L), r.people)
    }

    @Test fun peopleCardWordsEachModeAndListsWithBeforeMentioned() = runComposeUiTest {
        show(
            entryOf(
                withPeople = listOf(PersonRef(7, "Sam"), PersonRef(9, "Alex")),
                mentioned = listOf(PersonRef(8, "Zoe")),
            ).copy(contactModes = mapOf(7L to ContactMode.IN_PERSON, 9L to ContactMode.MESSAGES)),
        )
        onNodeWithText("with · in person").assertExists()
        onNodeWithText("with · messages").assertExists()
        val top = { tag: String -> onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top }
        assertTrue(top("person-with-7") < top("person-with-9"))
        assertTrue(top("person-with-9") < top("person-mentioned-8"))
    }

    @Test fun saveToStartsFromTheRenderedSentence() = runComposeUiTest {
        show()
        openSaveTo(0)
        onNodeWithTag("save-to-text").assertTextContains("Lunch with Zoe.")
    }

    @Test fun findDetailsShownWhenOnAndEnabledOnlyWhenNanoReady() = runComposeUiTest {
        var s by mutableStateOf(state.copy(suggestionsEnabled = true, nano = NanoReadiness.CHECKING))
        var taps = 0
        setContent {
            LatticeTheme {
                EntryContent(
                    state = s,
                    onBack = {},
                    onEdit = {},
                    onOpenPerson = {},
                    onSaveTo = { _, _, _, _, _ -> },
                    onFindDetails = { taps++ },
                    onMessageShown = {},
                )
            }
        }
        onNodeWithText("Find details").assertIsNotEnabled()
        s = s.copy(nano = NanoReadiness.READY)
        waitForIdle()
        onNodeWithText("Find details").assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(1, taps)
    }

    @Test fun editButtonOpensEditor() = runComposeUiTest {
        val r = show()
        onNodeWithContentDescription("Edit").assertExists()
        assertEquals(0, onAllNodesWithText("\u270E", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size) // an icon now (#123)
        onNodeWithTag("edit").performClick()
        waitForIdle()
        assertEquals(1, r.edits.size)
    }

    @Test fun longPressSentenceOffersSaveTo() = runComposeUiTest {
        show()
        onNodeWithText("Save to…").assertDoesNotExist()
        onNodeWithTag("sentence-1").performTouchInput { longClick() }
        waitForIdle()
        onNodeWithText("Save to…").assertExists()
        onNodeWithText("Save to…").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("save-to-text")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("save-to-text").assertTextContains("She starts a new job Monday!")
        onNodeWithText("Gift idea").assertExists()
    }

    @Test fun saveToSendsPersonCategoryAndSentence() = runComposeUiTest {
        val r = show()
        openSaveTo(1)
        onNodeWithTag("save-person-8").performClick()
        onNodeWithTag("save-category-1").performClick()
        onNodeWithTag("save-to-confirm").performClick()
        waitForIdle()
        assertEquals(listOf(Triple(8L, SaveTarget.Category(1, "Notes") as SaveTarget, "She starts a new job Monday!")), r.saves)
    }

    @Test fun aSaveIsKeyedByTheRawSentenceAndSavesTheRenderedText() = runComposeUiTest {
        // "Met @zoe." and "Met Zoe." show alike; their saves must not share one in-flight key.
        val r = show()
        openSaveTo(0)
        onNodeWithTag("save-person-8").performClick()
        onNodeWithTag("save-category-1").performClick()
        onNodeWithTag("save-to-confirm").performClick()
        waitForIdle()
        assertEquals(listOf("Lunch with @zoe."), r.sentences)
        assertEquals("Lunch with Zoe.", r.saves.single().third)
    }

    @Test fun editedTextIsSaved() = runComposeUiTest {
        val r = show()
        openSaveTo(1)
        onNodeWithTag("save-to-text").performTextReplacement("New job Monday")
        onNodeWithTag("save-person-8").performClick()
        onNodeWithTag("save-category-gift").performClick()
        onNodeWithTag("save-to-confirm").performClick()
        waitForIdle()
        assertEquals(listOf(Triple(8L, SaveTarget.GiftIdea as SaveTarget, "New job Monday")), r.saves)
    }

    @Test fun saveNeedsACategory() = runComposeUiTest {
        show()
        openSaveTo(0)
        onNodeWithTag("save-person-7").performClick()
        onNodeWithTag("save-to-confirm").assertIsNotEnabled()
    }

    @Test fun aFailedSaveKeepsTheSheetAndItsDraft() = runComposeUiTest {
        saveSucceeds = false
        val r = show()
        openSaveTo(1)
        onNodeWithTag("save-to-text").performTextReplacement("New job Monday")
        onNodeWithTag("save-person-8").performClick()
        onNodeWithTag("save-category-1").performClick()
        onNodeWithTag("save-to-confirm").performClick()
        waitForIdle()
        assertEquals(1, r.saves.size)
        onNodeWithTag("save-to-text").assertTextContains("New job Monday")
        onNodeWithTag("save-to-confirm").assertIsEnabled()
    }

    @Test fun aSuccessfulSaveClosesTheSheet() = runComposeUiTest {
        show()
        openSaveTo(1)
        onNodeWithTag("save-person-8").performClick()
        onNodeWithTag("save-category-1").performClick()
        onNodeWithTag("save-to-confirm").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("save-to-text")).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun saveIsDisabledWhileTheSameRequestIsStillWriting() = runComposeUiTest {
        // A save for Zoe and this sentence is still writing (from a sheet dismissed earlier).
        show(state.copy(savesInFlight = setOf(SaveRequest.Sentence(8, "She starts a new job Monday!"))))
        openSaveTo(1)
        onNodeWithTag("save-person-8").performClick()
        onNodeWithTag("save-category-1").performClick()
        onNodeWithTag("save-to-confirm").assertIsNotEnabled()
        // Another person is another request.
        onNodeWithTag("save-person-7").performClick()
        onNodeWithTag("save-to-confirm").assertIsEnabled()
    }

    @Test fun aLateSaveClosesOnlyTheSheetItWasSubmittedFrom() = runComposeUiTest {
        var finish: ((Boolean) -> Unit)? = null
        setContent {
            LatticeTheme {
                EntryContent(
                    state = state,
                    onBack = {},
                    onEdit = {},
                    onOpenPerson = {},
                    onSaveTo = { _, _, _, _, done -> finish = done },
                    onFindDetails = {},
                    onMessageShown = {},
                )
            }
        }
        openSaveTo(1)
        onNodeWithTag("save-person-8").performClick()
        onNodeWithTag("save-category-1").performClick()
        onNodeWithTag("save-to-confirm").performClick()
        waitForIdle()
        // Sheet A is dismissed while its save still writes; sheet B opens on the same sentence.
        // Tap the scrim above the sheet.
        onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(centerX, 5f)) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("save-to-text")).fetchSemanticsNodes().isEmpty() }
        openSaveTo(1)
        onNodeWithTag("save-to-text").performTextReplacement("Draft in B")
        runOnIdle { finish!!(true) }
        waitForIdle()
        onNodeWithTag("save-to-text").assertTextContains("Draft in B")
    }

    @Test fun onlyASuccessfulSaveFromTheOpenSheetClosesIt() {
        assertTrue(sheetClosesAfterSave(saved = true, submittedFrom = 2, current = 2, open = true))
        assertFalse(sheetClosesAfterSave(saved = false, submittedFrom = 2, current = 2, open = true))
        assertFalse(sheetClosesAfterSave(saved = true, submittedFrom = 1, current = 2, open = true))
        assertFalse(sheetClosesAfterSave(saved = true, submittedFrom = 2, current = 2, open = false))
    }
}
