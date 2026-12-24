# Data (backup and restore) and Daylio import redesign (#171, with #102) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Restyle the Data screen ("Backup & restore") and the Daylio import from core/ui pieces (cards, status lines, results in the card they came from, a step indicator, a pinned Import), keeping every safeguard; and let a Daylio backup refused as already imported still save its other attachments (#102).

**Architecture:** Each screen splits into a thin route (`DataScreen`, `DaylioImportScreen`: view model, lifecycle, pickers) and a stateless content composable (`DataContent`, `DaylioImportContent`) that holds the back handler, the layout and the dialogs, so all of it is testable on the JVM. `DataViewModel` gains the message's card and kind, the working card and `recentFailure`; `DaylioImportViewModel.Failed` gains the refused backup's other attachments. core/data gains one pure count (`otherAttachmentCount`), which `summarize` also uses.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (Material 3), JVM Compose UI tests (`runComposeUiTest` from `androidx.compose.ui.test.v2`), `androidx.navigationevent` (`DirectNavigationEventInput` for system Back in tests).

**Spec:** `docs/superpowers/specs/2026-12-22-data-and-daylio-redesign-design.md` (read it whole: "Safeguards that must not change" and the inventory table). Mockup: `docs/superpowers/mockups/data-redesign.html`. Issues #171 and #102.

## Global Constraints

- **No behaviour change** in export, import, auto-backup, recovery or the Daylio import. Kept exactly: `DataUiState.holdsBack` + `NavigationBackHandler` + `backEnabled`; "Replace everything?" `ConfirmDialog` (question, warning, photo warning); the undismissable restart dialog with its photos-pending variant; controls disabled while busy or imported; `documents == null` disables everything; `refreshPhotoRecovery` and `recheckBackupHealth` on resume. Daylio: `holding` (Importing, SavingAttachments, Attachments, Done); the confirmation; the undismissable attachments (Save / Skip) and done dialogs; a file refusal back to step 1, any other error keeping the mapping; "Importing files is not available on this device.".
- **Copy:** every existing string stays and keeps its wording. New strings only: "Backup & restore" (reuse `settings_backup_restore`), `data_restore` "Restore a Lattice backup", `data_from_daylio` "From Daylio", `data_dismiss` "Dismiss", `data_auto_backup_not_encrypted` "Backups are not encrypted." (split off `data_auto_backup_explainer`, whose value loses its last sentence), `data_backup_failed_since` "Last backup: %1$s. The last try failed on %2$s." (the spec's sentence), the step labels `daylio_step_file` "File", `daylio_step_match` "Match", `daylio_step_import` "Import", `daylio_step_of` "Step %1$d of %2$d", plural `daylio_import_entries` "Import %1$d entry" / "Import %1$d entries".
- Build from core/ui: `SubPageScaffold`, `SectionCard`, `StatusLine`/`StatusKind`, `ConfirmDialog`, `PinnedSaveBar`, `Spacing`, `LatticeIcons`. No literal colours; spacing through `Spacing`.
- Keep the tags `auto-backup-load-error` and `auto-backup-stopped`.
- No symbol glyphs in text (`LatticeIconsTest.noControlIsAGlyph`): the step numbers are digits drawn in a circle, not "①".
- A row whose trailing control can outgrow it gives the text `weight(1f)` and is tested at `fontScale = 2f` in a 360 dp box.
- Tests use invented data only; nothing is logged.
- Gradle only through `bash C:/Users/blain/AppData/Local/Temp/claude/gradle-locked.sh <worktree> <tasks>`, one invocation per call, foreground.

## Decisions this plan makes (beyond the spec)

- The automatic backup card keeps its heading string `data_auto_backup` ("Automatic backup folder"): the spec's copy rule wins over the mockup's shorter heading.
- Photos left out reads as one attention line, "Last backup: {date} · N photos couldn't be included" (`settings_two_parts`, as the mockup), not two lines.
- `recentFailure` with no backup ever reads "Last backup: none yet. The last try failed on {date}."
- The photo-recovery card and Reminders' notifications-off banner are the same piece: it moves to core/ui as `StatusCard` (CLAUDE.md: a second screen's piece moves to core/ui).
- Step 1's card has the heading "Import from Daylio" (existing `data_daylio_button`, as the mockup); step 3's card has none (the mockup's "Importing" is not in the spec's copy).
- Activity rows: the name column `weight(1f)` and the choice menu capped at 180 dp (`widthIn(max)`, its label ellipsized), so at large text the menu never takes the whole row. (Built this way instead of two weights, which would halve the name's room even beside a short menu.)
- **#102** fits here: it needs only a count in core/data (`otherAttachmentCount`, `saveOtherAttachments` already works from the backup alone). On an `ALREADY_IMPORTED` refusal with other attachments, step 1 also shows the existing attachments sentence (`daylio_attachments_text`, which says "unencrypted"), the existing "Save N other attachments…" button, then a working line ("Saving the other attachments…") and a result line (existing `daylio_attachments_saved` good, or the existing failure strings as problem). Back is held while that save runs (a cancelled copy would leave partial files), "Choose another file" is disabled meanwhile, and nothing is written to the journal. A failed save keeps the button for a retry.

## Review Focus

1. **System Back during a confirmed import** (and after it) is held on the restyled screen, and passes through otherwise → `systemBackIsHeldWhileAnImportIsWritten` (Task 4).
2. **Large text on the mapping:** a long activity name and a long tracker choice both keep a visible width at font scale 2 → `aLongActivityKeepsItsNameAndMenuWithLargeText` (Task 6).
3. **Large text on a result:** a long "Import failed: …" line keeps its ✕ inside the card at font scale 2 → `theDismissKeepsItsWidthWithLargeText` (Task 4).
4. **Saving a refused backup's attachments** holds Back and disables "Choose another file" until it ends → `savingARefusedBackupsAttachmentsHoldsBack` (Task 6) and `aRefusedDuplicateOffersItsOtherAttachments` (Task 5).
5. **A failure with no backup ever, not yet stopped,** says so instead of "none yet" alone → `aFailureWithNoBackupYetIsRecent` (Task 3).

---

### Task 1: `otherAttachmentCount` in core/data (#102)

**Files:**
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/daylio/DaylioAttachments.kt`, `DaylioImporter.kt` (`summarize` uses it)
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/daylio/DaylioAttachmentsTest.kt`

**Interfaces:**
- Produces: `fun otherAttachmentCount(backup: DaylioBackup): Int` — how many non-photo members (`AssetKind.OTHER`, distinct by `path`) some entry uses: what `saveOtherAttachments` would write.

- [ ] **Step 1: Test** `otherAttachmentsAreCountedPerMember`: a backup with a photo, two OTHER assets sharing one checksum used by two entries, one more OTHER used, and one OTHER no entry uses → `2`; a photo-only backup → `0`.
- [ ] **Step 2: Run** `:core:data:jvmTest --tests "*DaylioAttachmentsTest*"` → compile failure.
- [ ] **Step 3: Implement**; `summarize`'s `others` becomes `otherAttachmentCount(backup)`.
- [ ] **Step 4: Run** `:core:data:jvmTest --tests "*Daylio*"` → pass.
- [ ] **Step 5: Commit** `feat(daylio): count a backup's other attachments on their own (#102)`.

### Task 2: `StatusCard` in core/ui

**Files:**
- Modify: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/StatusLine.kt` (expose the kind's colour)
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/StatusCard.kt`
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/RemindersScreen.kt` (`NotificationsOffBanner` uses it)
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/components/StatusCardTest.kt`

**Interfaces:**
- Produces: `@Composable fun StatusKind.colour(): Color` (StatusLine uses it).
- Produces: `@Composable fun StatusCard(kind: StatusKind, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null)`: an `OutlinedCard` (container `surfaceContainerLow`, 1 dp border in `kind.colour()`) holding a `Row` of `StatusLine(kind, text, Modifier.weight(1f))` and the optional action.

- [ ] **Step 1: Test** `showsItsLineAndAction` (text, `status-icon-attention`, the action's text); `theActionKeepsItsWidthWithLargeText` (font scale 2, 360 dp, a long text: the action's bounds width > 0 and inside the root).
- [ ] **Step 2: Run** `:core:ui:jvmTest --tests "*StatusCardTest*"` → compile failure.
- [ ] **Step 3: Implement**; Reminders' banner becomes `StatusCard(Attention, …, Modifier.testTag("notifications-off")) { TextButton(Open settings) }`.
- [ ] **Step 4: Run** `:core:ui:jvmTest --tests "*Status*"` and `:features:settings:jvmTest --tests "*RemindersContentTest*"` → pass.
- [ ] **Step 5: Commit** `feat(ui): StatusCard, a status line in a bordered card (#171)`.

### Task 3: `DataViewModel`: the message's card, the working card, `recentFailure`, the status

**Files:**
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/DataViewModel.kt`, strings (`data_backup_failed_since`)
- Test: `DataViewModelTest.kt`, `AutoBackupViewModelTest.kt`, `Resolve.kt` (`fun DataMessage?.english() = this?.text.english()`, so the existing assertions stay as written)

**Interfaces:**
- Produces:
  ```kotlin
  enum class DataCard { Export, Import }
  data class DataMessage(val text: UiText, val card: DataCard, val kind: StatusKind)
  // DataUiState: message: DataMessage?; working: DataCard? = null; val busy get() = working != null
  // AutoBackupUiState: recentFailure: Instant? = null
  /** The automatic backup's line; [kind] null is a muted line. */
  data class AutoBackupStatus(val kind: StatusKind?, val text: UiText)
  val AutoBackupUiState.status: AutoBackupStatus?
  ```
- Messages: export saved → (Export, Good); saved with photos left out → (Export, Attention); export failed → (Export, Problem); every read failure, refusal and "Import failed" → (Import, Problem). `working`: Export during `export`, Import during `importFrom` and `confirmImport`.
- `recentFailure` = stored failure when `failure > last` (or no last), and not `backupStopped`.
- `status`, the first that applies: `loadError` → null; `lostMessage` → Problem; `stoppedMessage` → Problem; `recentFailure` → Attention `data_backup_failed_since(lastBackupText ?: data_last_backup_none, failure's date)`; `leftOutMessage` with a folder and a backup → Attention `settings_two_parts(data_last_backup(text), leftOut)`; folder and a backup → Good `data_last_backup(text)`; folder → null kind `data_last_backup(data_last_backup_none)`; else null.

- [ ] **Step 1: Tests.** DataViewModelTest: `eachResultBelongsToItsCard` (export saved, left out, failed, refused, read failed, commit failed: card and kind), `theWorkingCardFollowsTheAction` (export gated by a `CompletableDeferred` → Export; a read gated → Import; a commit gated → Import; after each → null). AutoBackupViewModelTest: `recentFailureAfterTheLastBackup`, `noRecentFailureBeforeTheLastBackup`, `recentFailureIsNullWhenStopped`, `aFailureWithNoBackupYetIsRecent` (status reads "Last backup: none yet. The last try failed on 2026-12-04."), `theStatusPerState` (each of the seven: kind and English text; load error → null).
- [ ] **Step 2: Run** `:features:settings:jvmTest --tests "*DataViewModelTest*" --tests "*AutoBackupViewModelTest*"` → compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same → pass.
- [ ] **Step 5: Commit** `feat(settings): data results know their card; a recent backup failure (#171)`.

### Task 4: The Data screen

**Files:**
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/DataScreen.kt` (`DataScreen` route + `DataContent`), strings
- Test: `features/settings/src/jvmTest/kotlin/com/lattice/features/settings/DataContentTest.kt`

**Interfaces:**
- Produces: `@Composable internal fun DataContent(state: DataUiState, auto: AutoBackupUiState, available: Boolean, actions: DataActions, onDaylioImport: (() -> Unit)?, modifier: Modifier = Modifier)` with `class DataActions(val onExport, onImport, onChooseFolder, onTurnOff, onRetryLoad, onDismissMessage, onConfirmImport, onCancelImport, onImportCompleted, onBack: () -> Unit)`. It holds the back handler (`isBackEnabled = state.holdsBack`), the scaffold (title `settings_backup_restore`, `backEnabled = !state.holdsBack`) and both dialogs, unchanged in content.
- Layout: the unavailable line (muted, tag `data-unavailable`) at the top when `!available`; `StatusCard(Attention, photoRecoveryMessage)` (tag `data-photo-recovery`); `SectionCard`s "Automatic backup folder" (status line (tag `auto-backup-status`; `auto-backup-stopped` kept on the stopped line), "Folder: …", explainer, attention "Backups are not encrypted.", folder error as problem, load error as problem (tag kept) + Retry, the folder buttons as today), "Export" (explainer, attention warning, bar `data-working-export`, Button, result `data-result-export`), "Restore a Lattice backup" (explainer, bar `data-working-import`, OutlinedButton, result `data-result-import`), "From Daylio" (only when `onDaylioImport != null && available`). A result: `Row { StatusLine(kind, text, Modifier.weight(1f)); IconButton(Close, "Dismiss") }`.

- [ ] **Step 1: Tests** in `DataContentTest`: `eachResultShowsInItsCardWithItsKind` (export good/attention/problem, import problem: inside the right `data-result-*`, with its `status-icon-*`; the other absent), `dismissClearsTheResult`, `theBarSitsInTheWorkingCard`, `theAutoBackupStatusPerState` (seven `AutoBackupUiState`s → kind icon and text in `auto-backup-status`; the stopped tag), `thePhotoRecoveryCardOnlyWithItsMessage`, `unavailableDisablesEveryAction` (the line shows; Export, Import and folder buttons disabled; no "From Daylio"), `busyOrImportedDisablesTheFileButtons`, `theNotEncryptedLineIsAttention`, `theLoadErrorShowsRetry`, `systemBackIsHeldWhileAnImportIsWritten` (committing → held; imported → held, and the restart dialog shows with no dismiss; neither → passes through to the fallback), `theReplaceConfirmShowsTheCountsAndWarnings`, `theDismissKeepsItsWidthWithLargeText`.
- [ ] **Step 2: Run** `--tests "*DataContentTest*"` → compile failure.
- [ ] **Step 3: Implement**; `DataScreen` keeps the resume effect and builds `DataActions` from the view model and `documents`.
- [ ] **Step 4: Run** `:features:settings:jvmTest` → pass.
- [ ] **Step 5: Commit** `feat(settings): backup and restore as cards with results in place (#171)`.

### Task 5: Daylio view model: a refused backup's other attachments (#102)

**Files:**
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/daylio/DaylioImportViewModel.kt`
- Test: `DaylioImportViewModelTest.kt`

**Interfaces:**
- Produces: `Failed(message: UiText, others: Int = 0, savingOthers: Boolean = false, othersResult: OthersResult? = null)`, `data class OthersResult(val text: UiText, val saved: Boolean)`; `fun saveRefusedAttachments(create: CreateFile)`; `val DaylioImportState.holdsBack: Boolean` (Importing, SavingAttachments, Attachments, Done, and Failed while `savingOthers`). `reset()` and `onFilePicked` do nothing while `savingOthers`.

- [ ] **Step 1: Tests:** `aRefusedDuplicateOffersItsOtherAttachments` (import a backup with an other attachment, then a fresh view model picks it again → Failed "already in your journal", `others == 1`; `saveRefusedAttachments` gated → `savingOthers`, `holdsBack`; then `othersResult` "1 other attachment saved." with `saved`, the file `daylio-2022-04-15-1.m4a` written, the entry count unchanged), `aRefusedDuplicateWithoutOthersOffersNothing` (`others == 0`), `aFailedSaveFromARefusedFileSaysSo` (`saved == false`, "The other attachments couldn't be saved."), `otherRefusalsOfferNothing` (not a zip → `others == 0`).
- [ ] **Step 2: Run** `--tests "*DaylioImportViewModelTest*"` → compile failure.
- [ ] **Step 3: Implement.** On a summarize error whose problem is `ALREADY_IMPORTED`, `others = otherAttachmentCount(read)`; keep `backup`/`open` only when `others > 0`. The save reuses the existing result strings.
- [ ] **Step 4: Run** → pass.
- [ ] **Step 5: Commit** `feat(daylio): save the other attachments of a backup already imported (#102)`.

### Task 6: The Daylio import screen

**Files:**
- Modify: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/daylio/DaylioImportScreen.kt` (`DaylioImportScreen` route + `DaylioImportContent`), strings, `CLAUDE.md`
- Test: `features/settings/src/jvmTest/kotlin/com/lattice/features/settings/daylio/DaylioImportContentTest.kt`

**Interfaces:**
- Produces: `@Composable internal fun DaylioImportContent(state: DaylioImportState, available: Boolean, actions: DaylioActions, modifier: Modifier = Modifier)`, `class DaylioActions(val onPick, onChoice: (Long, ActivityChoice) -> Unit, onGroup: (Long, ActivityChoice) -> Unit, onStartImport, onSaveAttachments, onSkipAttachments, onSaveRefusedAttachments, onImportCompleted, onBack)`; `fun DaylioImportState.step(): Int` (1, 2 or 3 as the spec says).
- Layout: step indicator (tag `daylio-steps`, read as "Step N of 3"); step 1 card; step 2: the mapping error as a problem line, the summary card, one card per group (`daylio-group-<id>`), rows with menus, same-name attention line, `PinnedSaveBar("Import N entries", saveModifier = testTag("daylio-import"))`; step 3 card. Dialogs unchanged.

- [ ] **Step 1: Tests:** `theStepFollowsTheState` (each state's "Step N of 3"), `theImportButtonCountsTheEntries` ("Import 1 entry", "Import 412 entries"; a click opens "Import from Daylio?"), `theSameNameWarningIsAttention` (only with New tracker), `aRefusalIsAProblemLineWithChooseAnother`, `readingIsAWorkingLine`, `importingShowsProgressThenImported`, `unavailableDisablesChoose`, `aRefusedDuplicateOffersItsAttachments` (button; saving → working line, buttons disabled; result line), `savingARefusedBackupsAttachmentsHoldsBack`, `systemBackIsHeldFromTheImport`, `theAttachmentsAndDoneDialogsStay`, `aLongActivityKeepsItsNameAndMenuWithLargeText`.
- [ ] **Step 2: Run** `--tests "*DaylioImportContentTest*"` → compile failure.
- [ ] **Step 3: Implement**; update CLAUDE.md (core/ui `StatusCard`; the settings line's Data and Daylio screens; the Daylio "Screen:" bullet for #102).
- [ ] **Step 4: Run** `:features:settings:jvmTest :features:settings:compileCommonMainKotlinMetadata :core:ui:jvmTest :core:data:jvmTest --tests "*Daylio*"` style runs → pass.
- [ ] **Step 5: Commit** `feat(daylio): steps, group cards and a pinned Import (#171)`.
