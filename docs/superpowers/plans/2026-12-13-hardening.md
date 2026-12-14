# Hardening Pass Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Unsaved drafts survive a background kill, a stopped automatic backup is visible, the database opens off the main thread, and SAF picker results survive activity recreation (#4, #5, #6, #29).

**Architecture:**
- The editors mirror their editable form into the `SavedStateHandle` they already hold.
- The backup store records two more instants, and a pure function decides staleness.
- `MainActivity` opens the database in a coroutine behind a plain surface.
- `DocumentIo`'s pending callbacks move into a process-wide Koin single.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Koin, DataStore, WorkManager, kotlinx.serialization.

**Spec:** `docs/superpowers/specs/2026-12-13-hardening-design.md`

## Global Constraints

- One PR, branch `fix/hardening`, under ~100 files.
- **AppClock** is the only clock; JVM tests use `FixedAppClock`.
- **Repositories** return `DataResult` and rethrow `CancellationException`.
- **No new dependencies.**
- **Copy** never blames the owner, and never says "causes" or "makes you".
- **Never log** journal text.
- **Saved draft cap:** text or note over 100,000 characters is not saved.
- **Stale backup:** a folder is set and `now − (lastBackup ?: folderSetAt) > 3 days`.
- **Gradle:** `--max-workers=1 --no-parallel`, one invocation at a time, `./gradlew --stop` after each.

## Review Focus

1. **Editing an existing entry, then a background kill.** The restored draft must win over the database text, and `isDirty` must still be true, so Back asks before discarding.
2. **A draft restored, then saved.** The saved form is cleared, so reopening the editor later shows the database, not the old draft.
3. **A folder chosen before this update** (no `folderSetAt`) that has never backed up. It is not reported as stale, because Lattice can't know when it was set; the first `setFolder` or `recordSuccess` fixes it.
4. **`onNewIntent` (shortcut tap) while the database is still opening.** The shortcut is kept and applied once `App` appears. Debug hooks don't run before the open finishes.
5. **A picker cancelled after a recreation.** The pending callback is cleared, so a later pick doesn't call a stale callback twice.

---

### Task 1: Entry editor draft survives a background kill (#4)

**Files:**
- Create: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/entry/EditorDraft.kt`
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/entry/EntryEditorViewModel.kt`
- Test: `features/journal/src/jvmTest/kotlin/com/lattice/features/journal/entry/EntryEditorViewModelTest.kt`

**Interfaces:**
- Produces:
  - `const val DRAFT_TEXT_CAP = 100_000` in `EditorDraft.kt` (Task 2 imports it);
  - `@Serializable internal data class EditorDraft(val text: String, val valence: Double?, val energy: Double?, val occurredAtMs: Long)` (`Mood` is not serializable; null valence means no mood) stored as a JSON string under `EDITOR_DRAFT_KEY = "editor_draft"`.

- [ ] **Step 1: Write the failing tests** in `EntryEditorViewModelTest`. A "recreation" builds a second ViewModel with the same `SavedStateHandle` instance.
  - `newEntryDraftComesBackAfterRecreation`: `load(null)`, `setText("half written")`, `setMood(m)`. A new VM on the same handle, after `load(null)`, has `text == "half written"`, `mood == m` and `isDirty == true`.
  - `existingEntryDraftWinsOverTheDatabase`: save an entry "saved text". `load(id)`, then `setText("edited")`. A new VM on the same handle, after `load(id)`, has `text == "edited"`, `isDirty == true` and `baseline.text == "saved text"`.
  - `cleanEditorSavesNoDraft`: `load(id)` with no change leaves `handle.get<String>("editor_draft") == null`.
  - `savingClearsTheDraft`: after `setText` then `save()` completes, `handle.get<String>("editor_draft") == null`.
  - `overCapTextIsNotSaved`: `setText("x".repeat(100_001))` leaves `handle.get<String>("editor_draft") == null`.
- [ ] **Step 2: Run them; they fail** (no draft is written).
  Run: `./gradlew --max-workers=1 --no-parallel :features:journal:jvmTest --tests "*EntryEditorViewModelTest*"`.
  Expected: the five new tests FAIL; the others pass.
- [ ] **Step 3: Implement.**
  - **Writing:** in `init`, collect `_state` from `viewModelScope`. While `loaded && !saved`:
    - if `isDirty` and `text.length <= DRAFT_TEXT_CAP`, put the encoded `EditorDraft`;
    - otherwise remove the key.
    - Once `saved`, remove the key.
  - **Restoring:** in `load`, decode the key, if present, before building state. A draft replaces `text`, `mood` and `occurredAt`; the baseline stays the database's (or the new entry's defaults). Decode failures are ignored, and the key is removed.
- [ ] **Step 4: Run the test class; all pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit** `fix(journal): keep the editor's unsaved text across a background kill (#4)`.

### Task 2: Check-in draft survives a background kill (#4)

**Files:**
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/checkin/CheckInViewModel.kt`
- Test: `features/journal/src/jvmTest/kotlin/com/lattice/features/journal/checkin/CheckInViewModelTest.kt`

**Interfaces:**
- Consumes: `DRAFT_TEXT_CAP` (Task 1).
- Produces: `@Serializable private data class SavedForm(val face: String?, val energy: String?, val taps: List<Pair<Long, Double?>>, val with: List<Pair<Long, String?>>, val note: String)` under `CHECKIN_DRAFT_KEY = "checkin_draft"`. Enums are stored by `name`; an unknown name restores as null or is dropped.

- [ ] **Step 1: Write the failing tests:**
  - `checkInFormComesBackAfterRecreation`: `selectFace`, tap a toggle tracker and a count tracker twice, `toggleWith(p)`, `setMode(p, mode)`, `setNote("n")`. A new VM on the same handle has the same face, `board` active and count values, the selected person with its mode, and `note == "n"`.
  - `emptyCheckInSavesNoDraft`: a fresh VM leaves the key null.
  - `savedCheckInClearsTheDraft`: after a successful `save()`, the key is null.
  - `overCapNoteIsNotSaved`: a note of 100,001 characters leaves the key null.
- [ ] **Step 2: Run them; they fail.**
  Run: `./gradlew --max-workers=1 --no-parallel :features:journal:jvmTest --tests "*CheckInViewModelTest*"`.
  Expected: the new tests FAIL.
- [ ] **Step 3: Implement.**
  - **Restoring:** in `init`, before the photo restore, decode the key into `form` (keeping insertion order).
  - **Writing:** collect `form`. Remove the key when the form is empty (no face, taps, with or note), when `saved`, or when the note is over the cap; otherwise write it.
- [ ] **Step 4: Run; all pass.**
- [ ] **Step 5: Commit** `fix(journal): keep an unsaved check-in across a background kill (#4)`.

### Task 3: Stopped automatic backups are visible (#5)

**Files:**
- Create: `features/settings/src/commonMain/kotlin/com/lattice/features/settings/BackupHealth.kt`
- Modify:
  - `features/settings/.../AutoBackupSettings.kt`;
  - `features/settings/.../DataViewModel.kt`;
  - `features/settings/.../DataScreen.kt`;
  - `features/settings/.../SettingsScreen.kt` and `SettingsNavigation.kt`;
  - `app/src/main/kotlin/com/lattice/backup/BackupFolderStore.kt`;
  - `app/src/main/kotlin/com/lattice/backup/BackupWorker.kt`.
- Test:
  - `features/settings/src/jvmTest/.../BackupHealthTest.kt` (new);
  - `DataViewModelTest.kt`;
  - `FakeAutoBackupSettings.kt` (add the two flows and `simulate…` setters).

**Interfaces:**
- Produces:
  - `AutoBackupSettings.folderSetAt: Flow<Instant?>`;
  - `AutoBackupSettings.lastFailure: Flow<Instant?>`;
  - `fun backupStopped(folder: String?, lastBackup: Instant?, folderSetAt: Instant?, now: Instant): Boolean`;
  - `const val STALE_BACKUP_AFTER = 3.days`;
  - `AutoBackupUiState.stoppedMessage: String?`.

- [ ] **Step 1: Write the failing tests.**
  - **`BackupHealthTest`**, a truth table:
    - no folder → false;
    - last backup 2 days ago → false;
    - last backup 3 days + 1 minute ago → true;
    - no backup, folder set 4 days ago → true;
    - no backup, folder set 1 day ago → false;
    - no backup and no `folderSetAt` → false.
  - **`DataViewModelTest`:**
    - `stoppedBackupShowsAWarning`: folder set, last backup 5 days before the clock, so `stoppedMessage == "Automatic backups have stopped. Last backup: <yyyy-MM-dd HH:mm>."`;
    - `stoppedBackupMentionsTheLastFailure`: with a `lastFailure` after the last backup, the message ends with `" The last try failed on <yyyy-MM-dd>."`;
    - `neverBackedUpWarning`: no backup, folder set 4 days ago, so `"No automatic backup yet."`;
    - `freshBackupShowsNoWarning`: `stoppedMessage == null`.
- [ ] **Step 2: Run them; they fail** (nothing compiles yet, which counts as RED).
  Run: `./gradlew --max-workers=1 --no-parallel :features:settings:jvmTest`. Expected: FAIL.
- [ ] **Step 3: Implement.**
  - `backupStopped` is a pure function.
  - `DataViewModel` combines the two new flows into `StoredBackup` and computes the message with `clock.now()`.
  - `DataScreen` shows `stoppedMessage` in the auto-backup section, styled like `lostMessage`.
  - **The Settings "Data" row:**
    - `SettingsScreen` gets a `dataSubtitle: String` parameter;
    - `SettingsNavigation` collects `combine(folderUri, lastBackup, folderSetAt)` from Koin's `AutoBackupSettings` (`getOrNull`, since iOS and JVM bind none) with `AppClock`;
    - it passes `"Backups stopped"` when `backupStopped(...)` is true, otherwise `"Export or import everything"`.
  - **`BackupFolderStore`:**
    - keys `folder_set_ms` and `last_failure_ms`;
    - `setFolder(uri)` writes `folder_set_ms = clock.now()` (inject `AppClock`) and removes it when turning off;
    - `recordFailure(at: Instant)` writes `last_failure_ms`.
  - **`BackupWorker`:** call `store.recordFailure(clock.now())` on each path that returns `Result.success()` after the last attempt, and in `lost()`.
- [ ] **Step 4: Run; all pass.** Same command, then `:app:testDebugUnitTest --tests "*AppKoinGraphTest*"` (the store's new constructor argument). Expected: PASS.
- [ ] **Step 5: Commit** `fix(backup): say when automatic backups have stopped (#5)`.

### Task 4: Picker results survive activity recreation (#29)

**Files:**
- Create: `app/src/main/kotlin/com/lattice/data/PendingPick.kt`
- Modify:
  - `app/src/main/kotlin/com/lattice/data/DocumentIo.kt` (constructor takes a `DocumentCallbacks`; KDoc updated);
  - `app/src/main/kotlin/com/lattice/MainActivity.kt` (`DocumentIo(this, get())`);
  - `app/src/main/kotlin/com/lattice/di/AppKoinModule.kt` (`single { DocumentCallbacks() }`).
- Test: `app/src/test/kotlin/com/lattice/data/PendingPickTest.kt`

**Interfaces:**
- Produces:
  - `class PendingPick<T> { fun expect(onResult: (T) -> Unit); fun deliver(result: T?) }`;
  - `class DocumentCallbacks { val create = PendingPick<Uri>(); val open = PendingPick<Uri>(); val folder = PendingPick<Uri>() }`.

- [ ] **Step 1: Write the failing tests** (`PendingPick<String>`):
  - `deliversOnce`: `expect` then `deliver("a")` calls once; a second `deliver("b")` calls nothing.
  - `cancelClears`: `expect` then `deliver(null)` calls nothing, and a later `deliver("a")` calls nothing.
  - `newExpectReplacesOld`: two `expect` calls, then `deliver`, reaches only the second.
- [ ] **Step 2: Run; they fail** (the class is missing).
  Run: `./gradlew --max-workers=1 --no-parallel :app:testDebugUnitTest --tests "*PendingPickTest*"`.
- [ ] **Step 3: Implement** `PendingPick`. `DocumentIo` uses `callbacks.create/open/folder` instead of its fields. The launchers' result lambdas call `deliver(uri)`.
- [ ] **Step 4: Run; pass.**
- [ ] **Step 5: Commit** `fix(app): keep a picker's result when the activity is recreated (#29)`.

### Task 5: Open the database off the main thread (#6)

**Files:**
- Modify: `app/src/main/kotlin/com/lattice/MainActivity.kt`

**Interfaces:** none new.

- [ ] **Step 1: Implement.**
  - **Before the open:** after the launchers are registered, `setContent { LatticeTheme { Surface(Modifier.fillMaxSize()) {} } }`.
  - **The open:** `lifecycleScope.launch { val unopenable = withContext(Dispatchers.IO) { databaseUnopenable() } … }`. It sets `keyLost` on the main thread. It then shows `KeyLostScreen`, or runs `runDebugHooks(intent)` (only when `savedInstanceState == null`) and shows `App(...)`.
  - **A `ready` flag** is set once `App` is shown. `onNewIntent` updates `_pendingShortcut` always, but calls `runDebugHooks` only when `ready`.
  - `databaseUnopenable` no longer writes `keyLost` itself.
- [ ] **Step 2: Build.**
  Run: `./gradlew --max-workers=1 --no-parallel :app:assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 3: Commit** `fix(app): open the database off the main thread at start-up (#6)`.

### Task 6: Docs, verification, device smoke, PR

**Files:**
- Modify: `CLAUDE.md`. Update:
  - the Photos paragraph (drafts: the form is mirrored to `SavedStateHandle`, capped at 100,000 characters);
  - Automatic backup (`folderSetAt`, `lastFailure`, the 3-day warning);
  - Export and import (`DocumentCallbacks`: results survive recreation, not process death);
  - Room (the eager open runs on `Dispatchers.IO` behind a plain surface).

- [ ] **Step 1: Run the CLAUDE.md verification block**, step by step: tests, then lint, then assembleDebug, then the permissions check, with `--stop` between. Expected: all green.
- [ ] **Step 2: S10 smoke** (debug build).
  - **Cold start:** the app opens; a shortcut works.
  - **Editor draft:** type a draft, `adb shell am kill com.lattice.debug` while Lattice is in the background, reopen; the draft is back.
  - **Picker:** Data → Export → rotate in the picker → save; the file exists. Delete it afterwards.
  - Restore any setting changed.
- [ ] **Step 3: Commit the docs and open the PR** (Fixes #4, #5, #6, #29).
