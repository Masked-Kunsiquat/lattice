package com.lattice.features.settings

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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.lattice.core.data.backup.ExportForm
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.settings.encryption.EncryptionResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

/** Backup and restore (#171): cards, results in place, the status line, and the held Back. */
@OptIn(ExperimentalTestApi::class)
class DataContentTest {
    private val calls = mutableListOf<String>()
    private var unhandledBacks = 0
    private val back = DirectNavigationEventInput()
    private val dispatcher = NavigationEventDispatcher(onBackCompletedFallback = { unhandledBacks++ }).apply { addInput(back) }
    private val backOwner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = dispatcher
    }

    private val actions = DataActions(
        onExport = { calls += if (it == ExportForm.PLAIN) "export plain" else "export" },
        onImport = { calls += "import" },
        onOpenArrived = { calls += "open arrived" },
        onChooseFolder = { calls += "folder" },
        onTurnOff = { calls += "off" },
        onRetryLoad = { calls += "retry" },
        onDismissMessage = { calls += "dismiss" },
        onConfirmImport = { calls += "confirm" },
        onCancelImport = { calls += "cancel" },
        onImportCompleted = { calls += "restart" },
        onEncryption = { calls += it.name },
        onTurnOffEncryption = { calls += "encryption off" },
        onShare = { calls += "share" },
        onDeleteReadable = { calls += "delete readable in $it" },
        onTurnedOnSeen = { calls += "seen" },
        onUnlockSecret = { calls += "typed $it" },
        onUnlock = { calls += "unlock" },
        onCancelUnlock = { calls += "leave" },
        onBack = { calls += "back" },
    )

    private val folder = "content://tree/primary%3ADownload%2FLattice"
    private val last = LocalDateTime(2026, 12, 21, 9, 0)
    private val failed = LocalDateTime(2026, 12, 22, 9, 0)

    private fun ComposeUiTest.show(
        initial: DataUiState = DataUiState(encryption = EncryptionCard.Off),
        auto: AutoBackupUiState = AutoBackupUiState(summary = BackupSummary.Off),
        available: Boolean = true,
        daylio: Boolean = true,
        fontScale: Float? = null,
    ): (DataUiState) -> Unit {
        var state by mutableStateOf(initial)
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides backOwner,
                LocalDensity provides if (fontScale == null) density else Density(density.density, fontScale),
            ) {
                LatticeTheme {
                    Box(if (fontScale == null) Modifier else Modifier.width(360.dp)) {
                        DataContent(state, auto, available, actions, onDaylioImport = if (daylio) ({ calls += "daylio" }) else null)
                    }
                }
            }
        }
        return { state = it }
    }

    private fun ComposeUiTest.inside(tag: String, text: String) =
        onNode(hasText(text) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)

    private fun ComposeUiTest.iconInside(tag: String, kind: String) =
        onNode(hasTestTag("status-icon-$kind") and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)

    private fun message(text: String, card: DataCard, kind: StatusKind) = DataMessage(UiText.Raw(text), card, kind)

    @Test fun eachResultShowsInItsCardWithItsKind() = runComposeUiTest {
        val set = show()
        for ((card, kind) in listOf(
            DataCard.Export to StatusKind.Good,
            DataCard.Export to StatusKind.Attention,
            DataCard.Export to StatusKind.Problem,
            DataCard.Import to StatusKind.Problem,
        )) {
            set(DataUiState(message = message("Result ${card.name} ${kind.name}", card, kind)))
            val here = "data-result-${card.name.lowercase()}"
            val other = "data-result-${if (card == DataCard.Export) "import" else "export"}"
            inside(here, "Result ${card.name} ${kind.name}").assertExists()
            // Read out when it appears (feature review on #184).
            onNodeWithTag(here).assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            iconInside(here, kind.name.lowercase()).assertExists()
            onNodeWithTag(other).assertDoesNotExist()
        }
    }

    @Test fun dismissClearsTheResult() = runComposeUiTest {
        show(DataUiState(message = message("Export saved.", DataCard.Export, StatusKind.Good)))
        onNodeWithContentDescription("Dismiss").performScrollTo().performClick()
        assertEquals(listOf("dismiss"), calls)
    }

    @Test fun theBarSitsInTheWorkingCard() = runComposeUiTest {
        val set = show(DataUiState(working = DataCard.Export))
        onNodeWithTag("data-working-export").assertExists()
        onNodeWithTag("data-working-import").assertDoesNotExist()
        set(DataUiState(working = DataCard.Import))
        onNodeWithTag("data-working-import").assertExists()
        onNodeWithTag("data-working-export").assertDoesNotExist()
        set(DataUiState())
        onNodeWithTag("data-working-import").assertDoesNotExist()
    }

    @Test fun theAutoBackupStatusPerState() {
        val cases = listOf(
            BackupSummary.FolderLost to ("problem" to "Backup folder no longer available — choose it again"),
            BackupSummary.Stopped(last, failed) to
                ("problem" to "Automatic backups have stopped. Last backup: Dec 21, 9:00 AM. The last try failed on Dec 22."),
            BackupSummary.LastTryFailed(last, failed) to ("attention" to "Last backup: Dec 21, 9:00 AM. The last try failed on Dec 22."),
            BackupSummary.PhotosLeftOut(last, 3) to ("attention" to "Last backup: Dec 21, 9:00 AM · 3 photos couldn't be included"),
            BackupSummary.Ok(last) to ("good" to "Last backup: Dec 21, 9:00 AM"),
            BackupSummary.FirstSoon to (null to "Last backup: none yet"),
        )
        for ((summary, expected) in cases) {
            runComposeUiTest {
                show(auto = AutoBackupUiState(folder.takeIf { summary != BackupSummary.FolderLost }, summary, today = LocalDate(2026, 12, 22)))
                val (kind, text) = expected
                inside("auto-backup-status", text).assertExists()
                for (k in listOf("good", "working", "attention", "problem")) {
                    val icon = iconInside("auto-backup-status", k)
                    if (k == kind) icon.assertExists() else icon.assertDoesNotExist()
                }
                if (summary is BackupSummary.Stopped) {
                    inside("auto-backup-stopped", text).assertExists()
                } else {
                    onNodeWithTag("auto-backup-stopped").assertDoesNotExist()
                }
            }
        }
        // No folder: nothing beyond the explainer and "Choose backup folder".
        runComposeUiTest {
            show()
            onNodeWithTag("auto-backup-status", useUnmergedTree = true).assertDoesNotExist()
            onNodeWithText("Choose backup folder").assertExists()
            onNodeWithText("Turn off automatic backup").assertDoesNotExist()
        }
    }

    /** Until the settings are read, a pick could replace a folder the card has not shown yet. */
    @Test fun noFolderCanBeChosenBeforeTheSettingsAreRead() = runComposeUiTest {
        show(auto = AutoBackupUiState())
        onNodeWithText("Choose backup folder").assertIsNotEnabled()
    }

    @Test fun aFolderShowsItsNameAndBothButtons() = runComposeUiTest {
        show(auto = AutoBackupUiState(folder, BackupSummary.FirstSoon))
        onNodeWithText("Folder: Download/Lattice").assertExists()
        onNodeWithText("Change backup folder").performClick()
        onNodeWithText("Turn off automatic backup").performClick()
        assertEquals(listOf("folder", "off"), calls)
    }

    @Test fun withoutEncryptionThePageWarns() = runComposeUiTest {
        show()
        onNodeWithText("Anyone who gets a backup file can read your journal.").assertExists()
        onNodeWithTag("encryption-more").assertDoesNotExist()
        onNodeWithText(
            "Once a day Lattice saves a copy of everything to a folder you choose, and keeps the newest 7 lattice-backup files there. It never touches other files.",
        ).assertExists()
        assertEquals(1, onAllNodes(hasTestTag("status-icon-attention"), useUnmergedTree = true).fetchSemanticsNodes().size)
        onNode(hasTestTag("status-icon-problem"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun aFolderErrorIsAProblem() = runComposeUiTest {
        show(auto = AutoBackupUiState(error = UiText.Raw("Could not use that folder: no permission.")))
        onNodeWithText("Could not use that folder: no permission.").assertExists()
        onNode(hasTestTag("status-icon-problem"), useUnmergedTree = true).assertExists()
    }

    @Test fun theLoadErrorShowsRetry() = runComposeUiTest {
        show(auto = AutoBackupUiState(loadError = true))
        onNodeWithTag("auto-backup-load-error", useUnmergedTree = true).assertExists()
        onNodeWithText("Choose backup folder").assertDoesNotExist()
        onNodeWithText("Retry").performClick()
        assertEquals(listOf("retry"), calls)
    }

    @Test fun thePhotoRecoveryCardOnlyWithItsMessage() = runComposeUiTest {
        val set = show()
        onNodeWithTag("data-photo-recovery").assertDoesNotExist()
        set(DataUiState(photoRecoveryMessage = UiText.Raw("Some photos are still being restored. Restart Lattice to try again.")))
        inside("data-photo-recovery", "Some photos are still being restored. Restart Lattice to try again.").assertExists()
        iconInside("data-photo-recovery", "attention").assertExists()
    }

    @Test fun unavailableDisablesEveryAction() = runComposeUiTest {
        show(available = false)
        onNodeWithTag("data-unavailable").assertExists()
        onNodeWithText("Export and import are not available on this device.").assertExists()
        onNodeWithText("Export to file").assertIsNotEnabled()
        onNodeWithText("Import from file").assertIsNotEnabled()
        onNodeWithText("Choose backup folder").assertIsNotEnabled()
        onNodeWithText("From Daylio").assertDoesNotExist()
        onNodeWithText("Import from Daylio").assertDoesNotExist()
    }

    @Test fun theCardsAndTheirButtons() = runComposeUiTest {
        show()
        onNodeWithTag("data-unavailable").assertDoesNotExist()
        for (title in listOf("Backup & restore", "Automatic backup folder", "Encryption", "Export", "Restore a Lattice backup", "From Daylio")) {
            onNodeWithText(title).assertExists()
        }
        onNodeWithText("Encrypt backups").performScrollTo().performClick()
        onNodeWithText("Export to file").performScrollTo().performClick()
        onNodeWithText("Import from file").performScrollTo().performClick()
        onNodeWithText("Import from Daylio").performScrollTo().performClick()
        assertEquals(listOf("SET_UP", "export", "import", "daylio"), calls)
    }

    @Test fun noDaylioCardWithoutItsImport() = runComposeUiTest {
        show(daylio = false)
        onNodeWithText("From Daylio").assertDoesNotExist()
    }

    @Test fun busyOrImportedDisablesTheFileButtons() = runComposeUiTest {
        val set = show(DataUiState(working = DataCard.Export))
        for (button in listOf("Export to file", "Import from file", "Import from Daylio")) onNodeWithText(button).assertIsNotEnabled()
        onNodeWithText("Choose backup folder").assertIsEnabled()
        set(DataUiState(imported = true))
        for (button in listOf("Export to file", "Import from file", "Import from Daylio")) onNodeWithText(button).assertIsNotEnabled()
    }

    @Test fun theReplaceConfirmShowsTheCountsAndWarnings() = runComposeUiTest {
        show(DataUiState(pendingImport = ImportPreview(entries = 3, people = 1, trackers = 12, photoLoss = PhotoLoss.ALL, photosRemoved = 2)))
        onNodeWithText("Replace everything?").assertExists()
        onNodeWithText("Replace everything with: 3 entries, 1 person, 12 trackers?", substring = true).assertExists()
        onNodeWithText("Everything in Lattice now is deleted and cannot be recovered.", substring = true).assertExists()
        onNodeWithText("This backup has no photos: your 2 photos will be removed.", substring = true).assertExists()
        onNodeWithTag("confirm-cancel").performClick()
        onNodeWithTag("confirm-delete").performClick()
        assertEquals(listOf("cancel", "confirm"), calls)
    }

    @Test fun systemBackIsHeldWhileAnImportIsWritten() = runComposeUiTest {
        val set = show(DataUiState(working = DataCard.Import, committing = true))
        runOnIdle { back.backCompleted() }
        assertEquals(0, unhandledBacks)
        onNodeWithContentDescription("Back").assertIsNotEnabled()

        set(DataUiState(imported = true))
        runOnIdle { back.backCompleted() }
        assertEquals(0, unhandledBacks)
        onNodeWithText("Import complete").assertExists()
        onNodeWithText("Lattice will restart to load the imported data.").assertExists()
        onNodeWithText("Restart").performClick()
        assertEquals(listOf("restart"), calls)

        set(DataUiState(imported = true, importPhotosPending = true))
        onNodeWithText("Some photos are still being restored; Lattice will try again when it restarts.").assertExists()

        set(DataUiState())
        runOnIdle { back.backCompleted() }
        assertEquals(1, unhandledBacks)
    }

    // --- encryption (#195) ---

    private val on = EncryptionCard.On(since = "Dec 25", checked = "Dec 26", overdue = false)

    @Test fun theEncryptionCardWhenItIsOn() = runComposeUiTest {
        val set = show(DataUiState(encryption = on))
        onNodeWithText("On since Dec 25").assertExists()
        onNodeWithText("Only your password or your recovery code opens these backups. Last checked: Dec 26.").assertExists()
        onNodeWithText("It's been a while: check that you still know your password.").assertDoesNotExist()
        onNodeWithText("Anyone who gets a backup file can read your journal.").assertDoesNotExist()
        onNodeWithText("Share a backup\u2026").performScrollTo().performClick()
        onNodeWithText("Check my password").performClick()
        onNodeWithText("Change password").performClick()
        onNodeWithContentDescription("More encryption options").performClick()
        onNodeWithText("New recovery code").performClick()
        assertEquals(listOf("share", "CHECK", "CHANGE_PASSWORD", "NEW_CODE"), calls)
        set(DataUiState(encryption = on.copy(overdue = true)))
        onNodeWithText("It's been a while: check that you still know your password.").assertExists()
    }

    /** #195: what Android carries, and what its copy for Google lacks. */
    @Test fun theCardSaysWhatAndroidCarries() = runComposeUiTest {
        val on = EncryptionCard.On("Dec 25", "Dec 25", overdue = false)
        val made = PhoneCopy(LocalDate(2026, 12, 25), photos = true)
        val set = show(DataUiState(encryption = on, phone = PhoneBackupState()))
        onNodeWithTag("phone-backup").assertTextContains("No copy for a new phone yet.", substring = true)
        val lacks = mapOf(
            GoogleCopy.WHOLE to null,
            GoogleCopy.NO_PHOTOS to "has no photos",
            GoogleCopy.OLDER to "is an older one",
            GoogleCopy.NONE to "there is no copy there",
        )
        for ((google, says) in lacks) {
            set(DataUiState(encryption = on, phone = PhoneBackupState(made = made, google = google), phoneDay = "Dec 25"))
            onNodeWithTag("phone-backup").assertTextContains("as of Dec 25", substring = true)
            for (words in lacks.values.filterNotNull()) {
                onAllNodesWithText(words, substring = true).assertCountEquals(if (words == says) 1 else 0)
            }
        }
        set(DataUiState(encryption = EncryptionCard.Off, phone = PhoneBackupState()))
        onNodeWithTag("phone-backup").assertDoesNotExist()
    }

    @Test fun theCardSaysWhenAndroidsCopyIsNotAsItShouldBe() = runComposeUiTest {
        val on = EncryptionCard.On("Dec 1", "Dec 1", overdue = false)
        val made = PhoneCopy(LocalDate(2026, 12, 20), photos = true)
        val stopped = "Lattice hasn't made a new copy for Android in over 3 days."
        val set = show(DataUiState(encryption = on, phone = PhoneBackupState(), phoneStopped = true))
        onNodeWithText(stopped, substring = true).assertExists()
        onNodeWithTag("phone-backup").assertDoesNotExist() // "within a day" would no longer be true
        set(
            DataUiState(
                encryption = on,
                phone = PhoneBackupState(made = made, google = GoogleCopy.WHOLE, photosLeftOut = 2),
                phoneDay = "Dec 20",
                phoneStopped = true,
            ),
        )
        onNodeWithTag("phone-backup").assertTextContains("as of Dec 20", substring = true)
        onNodeWithText(stopped, substring = true).assertExists()
        onNodeWithText("2 photos can't be read.", substring = true).assertExists()
        set(DataUiState(encryption = on, phone = PhoneBackupState(made = made.copy(photos = false), google = GoogleCopy.NO_PHOTOS), phoneDay = "Dec 20"))
        onNodeWithTag("phone-backup").assertTextContains("over 2 GB", substring = true)
        onNodeWithText(stopped, substring = true).assertDoesNotExist()
    }

    @Test fun aBackupThatArrivedCanStillBeRestored() = runComposeUiTest {
        show(
            DataUiState(
                encryption = EncryptionCard.Off,
                phone = PhoneBackupState(arrived = PhoneCopy(LocalDate(2026, 12, 25), photos = false)),
                phoneDay = "Dec 25",
            ),
        )
        onNodeWithText("There's an encrypted backup from Dec 25 on this phone. It has no photos", substring = true).assertExists()
        onNodeWithText("Restore that backup").performScrollTo().performClick()
        assertEquals(listOf("open arrived"), calls)
    }

    @Test fun oldReadableBackupsAreDeletedOnlyAfterAsking() = runComposeUiTest {
        show(auto = AutoBackupUiState(folder, BackupSummary.Ok(last), encrypted = true, readable = 7, today = LocalDate(2026, 12, 22)))
        onNodeWithText("7 older backups here are not encrypted.").assertExists()
        for (button in listOf("confirm-cancel", "confirm-delete")) {
            onNodeWithText("Delete them\u2026").performClick()
            onNodeWithText("Delete 7 unencrypted backups?").assertExists()
            onNodeWithText("Only files named lattice-backup in Download/Lattice.", substring = true).assertExists()
            assertEquals(emptyList(), calls)
            onNodeWithTag(button).performClick()
        }
        assertEquals(listOf("delete readable in $folder"), calls)
    }

    @Test fun turningEncryptionOffAsksFirst() = runComposeUiTest {
        show(DataUiState(encryption = on))
        for (button in listOf("confirm-cancel", "confirm-delete")) {
            onNodeWithTag("encryption-more").performScrollTo().performClick()
            onNodeWithText("Turn off encryption").performClick()
            onNodeWithText("New backups can then be read by anyone who has the file.", substring = true).assertExists()
            assertEquals(emptyList(), calls)
            onNodeWithTag(button).performClick()
        }
        assertEquals(listOf("encryption off"), calls)
    }

    @Test fun unreadableSettingsSaySoAndCanBeSetUpAgain() = runComposeUiTest {
        show(DataUiState(encryption = EncryptionCard.Unreadable))
        inside("encryption-card", "Lattice can't read its encryption settings, so no backups are being made.").assertExists()
        iconInside("encryption-card", "problem").assertExists()
        onNodeWithTag("encryption-more").performScrollTo().performClick()
        onNodeWithText("New recovery code").assertDoesNotExist()
        onNodeWithText("Turn off encryption").assertExists()
        runOnIdle { back.backCompleted() }
        onNodeWithText("Set up again").performScrollTo().performClick()
        assertEquals("SET_UP", calls.last())
    }

    /** Every time: a readable export is only ever made because it was picked. */
    @Test fun anExportIsEncryptedUnlessPickedOtherwise() = runComposeUiTest {
        show(DataUiState(encryption = on))
        for (pick in listOf(null, "Not encrypted", null)) {
            onNodeWithText("Export to file").performScrollTo().performClick()
            onNodeWithText("Anyone who gets the file can read your journal and see your photos.").assertExists()
            if (pick != null) onNodeWithText(pick).performClick()
            onNodeWithText("Choose where\u2026").performClick()
        }
        assertEquals(listOf("export", "export plain", "export"), calls)
    }

    @Test fun nothingIsExportedBeforeTheSettingIsKnown() = runComposeUiTest {
        show(DataUiState(encryption = null))
        onNodeWithText("Export to file").assertIsNotEnabled()
        onNodeWithTag("encryption-card").assertDoesNotExist()
    }

    @Test fun thePasswordPageTakesTheWholePage() = runComposeUiTest {
        val set = show(DataUiState(encryption = on, unlock = UnlockUiState()))
        onNodeWithText("Export to file").assertDoesNotExist()
        onNodeWithTag("encryption-go-on").assertIsNotEnabled()
        onNodeWithTag("secret").performTextInput("a")
        set(DataUiState(encryption = on, unlock = UnlockUiState("a", UiText.Raw("No."))))
        onNodeWithText("No.").assertExists()
        onNodeWithTag("encryption-go-on").performClick()
        runOnIdle { back.backCompleted() }
        onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("typed a", "unlock", "leave", "leave"), calls)
        assertEquals(0, unhandledBacks)
        set(DataUiState(encryption = on, working = DataCard.Import, unlock = UnlockUiState("a")))
        onNodeWithTag("encryption-go-on").assertIsNotEnabled()
        onNodeWithText("Checking\u2026").assertExists()
        onNodeWithContentDescription("Back").assertIsEnabled() // a long restore can be left
    }

    @Test fun turningOnIsSaidOnceWithWhatHappensNext() = runComposeUiTest {
        val set = show(DataUiState(encryption = on, turnedOn = EncryptionResult.TURNED_ON))
        onNodeWithText("Your first encrypted backup is being made now.", substring = true).assertExists()
        onNodeWithText("Done").performClick()
        assertEquals(listOf("seen"), calls)
        set(DataUiState(encryption = on, turnedOn = EncryptionResult.TURNED_ON_NO_FOLDER))
        onNodeWithText("Automatic backup is off: choose a folder", substring = true).assertExists()
        set(DataUiState(encryption = on, turnedOn = EncryptionResult.TURNED_ON_BACKUP_LATER))
        onNodeWithText("Lattice couldn't start an encrypted backup right away.", substring = true).assertExists()
    }

    @Test fun aRestoreThatTurnedEncryptionOnSaysSo() = runComposeUiTest {
        val set = show(DataUiState(imported = true, importTurnedEncryptionOn = true))
        onNodeWithText("with the same password and recovery code", substring = true).assertExists()
        set(DataUiState(imported = true))
        onNodeWithText("with the same password and recovery code", substring = true).assertDoesNotExist()
    }

    @Test fun theDismissKeepsItsWidthWithLargeText() = runComposeUiTest {
        show(
            DataUiState(
                message = message(
                    "Import failed: the database could not be written to, so nothing changed at all. Nothing was changed.",
                    DataCard.Import,
                    StatusKind.Problem,
                ),
            ),
            fontScale = 2f,
        )
        onNodeWithTag("data-dismiss").performScrollTo()
        val dismiss = onNodeWithTag("data-dismiss").getBoundsInRoot()
        val root = onRoot().getBoundsInRoot()
        assertTrue(dismiss.right - dismiss.left > 24.dp, "dismiss width ${dismiss.right - dismiss.left}")
        assertTrue(dismiss.right <= root.right, "dismiss ends at ${dismiss.right}, root at ${root.right}")
    }
}
