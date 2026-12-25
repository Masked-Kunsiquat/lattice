package com.lattice.features.settings.daylio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.lattice.core.data.daylio.ActivityChoice
import com.lattice.core.data.daylio.ActivityRow
import com.lattice.core.data.daylio.DaylioImportReport
import com.lattice.core.data.daylio.DaylioSummary
import com.lattice.core.data.daylio.DaylioTagGroup
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Daylio import (#171, #102): steps, group cards, the pinned Import, and the held Back. Invented data only. */
@OptIn(ExperimentalTestApi::class)
class DaylioImportContentTest {
    private val calls = mutableListOf<String>()
    private var unhandledBacks = 0
    private val back = DirectNavigationEventInput()
    private val dispatcher = NavigationEventDispatcher(onBackCompletedFallback = { unhandledBacks++ }).apply { addInput(back) }
    private val backOwner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = dispatcher
    }

    private val actions = DaylioActions(
        onPick = { calls += "pick" },
        onChoice = { id, choice -> calls += "choice $id $choice" },
        onGroup = { id, choice -> calls += "group $id $choice" },
        onStartImport = { calls += "import" },
        onSaveAttachments = { calls += "save" },
        onSkipAttachments = { calls += "skip" },
        onSaveRefusedAttachments = { calls += "save refused" },
        onImportCompleted = { calls += "restart" },
        onBack = { calls += "back" },
    )

    private val report = DaylioImportReport(entries = 3, photosLeftOut = 0)
    private val refused = DaylioImportState.Failed(UiText.Raw("This Daylio backup is already in your journal."))

    private fun mapping(
        entries: Int = 1,
        rows: List<ActivityRow> = listOf(ActivityRow(10, "park", 1, 4, false, ActivityChoice.NewTracker, null)),
        trackers: List<TrackerEntity> = emptyList(),
        error: UiText? = null,
    ) = DaylioImportState.Mapping(
        summary = DaylioSummary(entries, 2, 0),
        rows = rows,
        groups = listOf(DaylioTagGroup(1, "Spots", 1)),
        sleepAvailable = false,
        existingTrackers = trackers,
        error = error,
    )

    private fun ComposeUiTest.show(
        initial: DaylioImportState,
        available: Boolean = true,
        fontScale: Float? = null,
    ): (DaylioImportState) -> Unit {
        var state by mutableStateOf(initial)
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides backOwner,
                LocalDensity provides if (fontScale == null) density else Density(density.density, fontScale),
            ) {
                LatticeTheme {
                    Box(if (fontScale == null) Modifier else Modifier.width(360.dp)) {
                        DaylioImportContent(state, available, actions)
                    }
                }
            }
        }
        return { state = it }
    }

    private fun ComposeUiTest.iconInside(tag: String, kind: String) =
        onNode(hasTestTag("status-icon-$kind") and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)

    @Test fun theStepFollowsTheState() = runComposeUiTest {
        val set = show(DaylioImportState.Idle)
        for ((state, step) in listOf(
            DaylioImportState.Idle to 1,
            DaylioImportState.Reading to 1,
            refused to 1,
            mapping() to 2,
            DaylioImportState.Importing(1, 3) to 3,
            DaylioImportState.SavingAttachments to 3,
            DaylioImportState.Attachments(report, 1) to 3,
            DaylioImportState.Done(report) to 3,
        )) {
            set(state)
            onNodeWithTag("daylio-steps").assertContentDescriptionEquals("Step $step of 3")
        }
    }

    @Test fun theImportButtonCountsTheEntries() = runComposeUiTest {
        val set = show(mapping(entries = 1))
        onNodeWithTag("daylio-import").assertTextEquals("Import 1 entry")
        set(mapping(entries = 412))
        onNodeWithTag("daylio-import").assertTextEquals("Import 412 entries").performClick()
        onNodeWithText("Import from Daylio?").assertExists()
        onNodeWithText("Add 412 entries and 2 photos from Daylio?").assertExists()
        onNodeWithTag("confirm-delete").performClick()
        assertEquals(listOf("import"), calls)
    }

    @Test fun theGroupCardHoldsItsRows() = runComposeUiTest {
        show(
            mapping(
                rows = listOf(
                    ActivityRow(10, "park", 1, 4, false, ActivityChoice.Place, null),
                    ActivityRow(11, "bench", 1, 1, true, ActivityChoice.Skip, null),
                ),
            ),
        )
        onNodeWithText("1 entry · 2 photos").assertExists()
        onNodeWithText("Choose what each activity becomes. Places and contexts are added to the entry's note.").assertExists()
        onNode(hasText("Spots") and hasAnyAncestor(hasTestTag("daylio-group-1"))).assertExists()
        onNode(hasText("1 entry · archived in Daylio") and hasAnyAncestor(hasTestTag("daylio-group-1")), useUnmergedTree = true).assertExists()
        onNodeWithText("Set all to…").performClick()
        onNodeWithText("Context").performClick()
        assertEquals(listOf("group 1 Context"), calls)
    }

    @Test fun theSameNameWarningIsAttention() = runComposeUiTest {
        val row = ActivityRow(10, "Reading", 1, 3, false, ActivityChoice.NewTracker, "Reading")
        val set = show(mapping(rows = listOf(row)))
        onNodeWithText("Same name as your Reading tracker").assertExists()
        iconInside("daylio-same-name-10", "attention").assertExists()
        set(mapping(rows = listOf(row.copy(choice = ActivityChoice.Skip))))
        onNodeWithTag("daylio-same-name-10", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun aMappingErrorIsAProblemLine() = runComposeUiTest {
        show(mapping(error = UiText.Raw("The import didn't finish. Try again.")))
        onNodeWithText("The import didn't finish. Try again. Nothing was added; your choices are kept.").assertExists()
        iconInside("daylio-mapping-error", "problem").assertExists()
    }

    @Test fun aRefusalIsAProblemLineWithChooseAnother() = runComposeUiTest {
        show(refused)
        onNodeWithText("This Daylio backup is already in your journal.").assertExists()
        iconInside("daylio-refusal", "problem").assertExists()
        onNodeWithTag("daylio-refusal").assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        onNodeWithTag("daylio-refused-others").assertDoesNotExist()
        onNodeWithText("Choose another file").performClick()
        assertEquals(listOf("pick"), calls)
    }

    @Test fun theFirstStepPicksAFile() = runComposeUiTest {
        show(DaylioImportState.Idle)
        onNodeWithText("Choose Daylio backup").performClick()
        assertEquals(listOf("pick"), calls)
    }

    @Test fun readingIsAWorkingLine() = runComposeUiTest {
        show(DaylioImportState.Reading)
        onNodeWithText("Reading the backup…").assertExists()
        onNode(hasTestTag("status-icon-working"), useUnmergedTree = true).assertExists()
        onNodeWithText("Choose Daylio backup").assertDoesNotExist()
    }

    @Test fun importingShowsProgressThenImported() = runComposeUiTest {
        val set = show(DaylioImportState.Importing(12, 38))
        onNodeWithText("Adding photos: 12 of 38").assertExists()
        iconInside("daylio-progress", "working").assertExists()
        set(DaylioImportState.Importing(38, 38))
        onNodeWithText("Adding entries…").assertExists()
        set(DaylioImportState.SavingAttachments)
        onNodeWithText("Saving the other attachments…").assertExists()
        set(DaylioImportState.Attachments(report, 2))
        onNodeWithText("Imported.").assertExists()
        iconInside("daylio-progress", "good").assertExists()
    }

    @Test fun unavailableDisablesChoose() = runComposeUiTest {
        show(DaylioImportState.Idle, available = false)
        onNodeWithText("Choose Daylio backup").assertIsNotEnabled()
        onNodeWithText("Importing files is not available on this device.").assertExists()
    }

    @Test fun aRefusedDuplicateOffersItsAttachments() = runComposeUiTest {
        val set = show(refused.copy(others = 2))
        onNodeWithText(
            "The backup also holds 2 other attachments (a video or audio clip, for example). Lattice can save them to a folder you choose, unencrypted. Nothing is saved unless you pick a folder.",
        ).assertExists()
        onNodeWithText("Save 2 other attachments…").performClick()
        assertEquals(listOf("save refused"), calls)

        set(refused.copy(others = 2, savingOthers = true))
        onNodeWithText("Saving the other attachments…").assertExists()
        onNodeWithText("Save 2 other attachments…").assertIsNotEnabled()
        onNodeWithText("Choose another file").assertIsNotEnabled()

        set(refused.copy(others = 2, othersResult = OthersResult(UiText.Raw("2 other attachments saved."), saved = true)))
        onNodeWithText("2 other attachments saved.").assertExists()
        iconInside("daylio-refused-others", "good").assertExists()
        onNodeWithText("Save 2 other attachments…").assertDoesNotExist()
        onNodeWithText("Choose another file").assertIsEnabled()

        set(refused.copy(others = 2, othersResult = OthersResult(UiText.Raw("The other attachments couldn't be saved."), saved = false)))
        iconInside("daylio-refused-others", "problem").assertExists()
        onNodeWithText("Save 2 other attachments…").assertIsEnabled()
    }

    @Test fun savingARefusedBackupsAttachmentsHoldsBack() = runComposeUiTest {
        val set = show(refused.copy(others = 1, savingOthers = true))
        runOnIdle { back.backCompleted() }
        assertEquals(0, unhandledBacks)
        onNodeWithContentDescription("Back").assertIsNotEnabled()
        set(refused.copy(others = 1))
        runOnIdle { back.backCompleted() }
        assertEquals(1, unhandledBacks)
    }

    @Test fun systemBackIsHeldFromTheImport() = runComposeUiTest {
        val set = show(mapping())
        runOnIdle { back.backCompleted() }
        assertEquals(1, unhandledBacks)
        for (state in listOf(
            DaylioImportState.Importing(0, 2),
            DaylioImportState.SavingAttachments,
            DaylioImportState.Attachments(report, 1),
            DaylioImportState.Done(report),
        )) {
            set(state)
            runOnIdle { back.backCompleted() }
            assertEquals(1, unhandledBacks, state.toString())
        }
    }

    @Test fun theAttachmentsAndDoneDialogsStay() = runComposeUiTest {
        val set = show(DaylioImportState.Attachments(report, 1))
        onNodeWithText("Other attachments").assertExists()
        onNodeWithText("Save 1 other attachment…").performClick()
        onNodeWithText("Skip").performClick()
        set(DaylioImportState.Done(report))
        onNodeWithText("Import complete").assertExists()
        onNodeWithText("Imported 3 entries.", substring = true).assertExists()
        onNodeWithText("Restart").performClick()
        assertEquals(listOf("save", "skip", "restart"), calls)
    }

    @Test fun aLongActivityKeepsItsNameAndMenuWithLargeText() = runComposeUiTest {
        val tracker =
            TrackerEntity(
                id = 5,
                tag = "walks",
                label = "Long walks along the river with friends",
                emoji = "🚶",
                kind = TrackerKind.TOGGLE,
                onBoard = true,
                boardOrder = 0,
            )
        show(
            mapping(
                rows = listOf(ActivityRow(10, "A very long activity name from Daylio indeed", 1, 9, false, ActivityChoice.ExistingTracker(5), null)),
                trackers = listOf(tracker),
            ),
            fontScale = 2f,
        )
        val root = onRoot().getBoundsInRoot()
        val name = onNodeWithTag("daylio-activity-10", useUnmergedTree = true).getBoundsInRoot()
        val menu = onNodeWithTag("daylio-choice-10", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(name.right - name.left > 80.dp, "name width ${name.right - name.left}")
        assertTrue(menu.right - menu.left > 48.dp, "menu width ${menu.right - menu.left}")
        assertTrue(menu.right <= root.right, "menu ends at ${menu.right}, root at ${root.right}")
    }
}
