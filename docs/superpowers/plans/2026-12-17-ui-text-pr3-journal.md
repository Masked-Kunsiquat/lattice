# View-model messages to string resources, part 3: journal and core/ai (#110)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** every message a journal screen shows comes from `strings.xml`. The data layer's last English refusals and core/ai's English text become codes, and `InvalidInput` is deleted. This closes #110, and also fixes #116, #117 and #118 and #119's four deferred minors.

**Architecture:** branch `refactor/ui-text-journal`, off main. It reuses what PR 1 and PR 2 built: `UiText`, `english()`, and `InputProblem` / `Refused` with `InputProblem.text()` in core/ui.
- Data layer: the check-in, tracker and photo-store refusals join `InputProblem`.
- core/ai: `OnDeviceAiException.Reason` loses `userMessage`. `NanoInitResult.Failed` carries a `NanoSetupProblem` code.
- Wording: journal words `Reason`, and settings words `NanoSetupProblem`.
- Cause chains: one helper, `findCause`, is shared by people's refusal lookup, journal, the Data screen and the Daylio screen.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform resources 1.13, kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-16-ui-text-design.md` (approved 2026-12-16). This is its "3. Journal, and core/ai's `userMessage` removed".

## Global Constraints

- Messages move word for word. A count uses `<plurals>`, and every plural form keeps its number.
- core/data and core/ai stay free of Compose: they report *what* went wrong as a code, never as copy.
- Compose resources don't unescape `%%`: write a single `%`.
- Tests resolve messages to English with `english()`, pinned to `Locale.ENGLISH` as in people and settings, and compare sentences.
- Never put a `UiText` in a `SavedStateHandle` (the editor and check-in drafts stay text-only).
- Repositories return `DataResult` and rethrow `CancellationException`. Never log entry text, names or photo bytes.
- Gradle: one invocation at a time, `--max-workers=2`, `./gradlew --stop` afterwards, and lint never in the same run as `assembleDebug`.

## Review Focus

1. **A Gemini Nano failure on the read view still reads its sentence.** For example, BACKGROUND_BLOCKED reads "Suggestions only work while Lattice is open on screen." Pinned by Task 2's `everyReasonHasText` and the existing `SuggestionsTest` cases.
2. **A failed setup in Settings → Suggestions reads as before**, for example "Couldn't set up suggestions: on-device AI isn't available on this phone". Pinned by Task 2's `setupFailureReadsItsSentence`.
3. **Daylio photos:** a photo the store refuses for good is still left out and counted, and "can't be added right now" still stops the import. The importer now decides by code, not by text. Pinned by Task 1's `DaylioImporterTest` cases, which keep passing.
4. **The tracker board:** a bad tag or a blank label still shows the same tracker error it did. Pinned by Task 1 through the existing `TrackerBoardViewModelTest`.
5. **A wrapped refusal is found everywhere:** on the Data screen (#116, no double period), on the Daylio screen (#118, back to choosing a file) and in the journal's "Find details" save. Pinned by Task 4's and Task 3's wrapped-refusal tests.

---

### Task 1: The last data-layer refusals are codes

**Files:**
- Modify: `core/data/.../util/InputProblem.kt`, `util/AppError.kt` (delete `InvalidInput`)
- Modify: `repository/JournalRepository.kt`, `repository/TrackerRepository.kt`, `photos/PhotoStore.kt`, `androidMain/.../photos/AndroidPhotoStore.kt`, `jvmMain/.../testing/InMemoryPhotoStore.kt`, `daylio/DaylioImporter.kt`
- Modify (KDoc): `repository/PersonMemoryRepository.kt:30-32` (#119 minor 1), `backup/BackupTransfer.kt:50-51` (#117), `PhotoStore.kt`, `TrackerRepository.kt`
- Modify: `core/ui/src/commonMain/composeResources/values/strings.xml`, `core/ui/.../text/InputProblemText.kt`
- Modify: `features/settings/.../TrackerBoardViewModel.kt` (`trackerErrorOrNull`)
- Modify: `features/journal/.../EntryEditorViewModel.kt` (`describe`) and `entry/read/EntryViewModel.kt:542`: drop the `InvalidInput` branches. Task 3 words them.
- Test: `JournalRepositoryTest`, `TrackerRepositoryTest`, `AndroidPhotoStoreTest`, `PhotoFilesTest`, `SampleDataTest`, `DaylioImporterTest`, plus the people repository tests for #119 minor 3

**Interfaces:**
- Produces: five new `InputProblem` entries, each worded in core/ui word for word:

  | Code | Wording |
  |---|---|
  | `CHECKIN_NEEDS_MOOD` | "A check-in needs a mood" |
  | `TRACKER_TAG_INVALID` | "Tag may contain only letters, digits and _" |
  | `TRACKER_LABEL_BLANK` | "Label is blank" |
  | `PHOTO_CANT_ADD` | "This photo can't be added." |
  | `PHOTO_CANT_ADD_NOW` | "This photo can't be added right now." |

  `AppError.ValidationError.InvalidInput` no longer exists. The `PHOTO_CANT_ADD` string constant and `AndroidPhotoStore.CANT_ADD` / `CANT_ADD_NOW` are deleted.

- [ ] **Step 1: Change the tests first.**
  - Each test that expected `InvalidInput` (`JournalRepositoryTest`, `TrackerRepositoryTest`, `AndroidPhotoStoreTest`, `PhotoFilesTest`, `SampleDataTest`) now asserts the `Refused` code from the table above.
  - Add people repository tests for the three codes #119 left untested: `NOT_IN_LINK`, `CONNECTION_BLANK` and `LABEL_NAME_BLANK`. Each refusal is asserted with `assertInvalid(result, InputProblem.X)`, in the test file for the repository that throws it.
- [ ] **Step 2: Run the tests and watch them fail.**
  Run: `./gradlew :core:data:jvmTest :core:data:testAndroidHostTest --max-workers=2`
  Expected: the build fails to compile (unresolved `InputProblem.CHECKIN_NEEDS_MOOD` and the other new codes). The three new people tests aren't in this run: those codes already exist, so they would pass, and nothing is learned from them until the full run.
- [ ] **Step 3: Make the change.**
  - Add the five codes and their `input_*` strings.
  - Throw `Refused` at each site.
  - `DaylioImporter` treats a photo as left out when `e is Refused && e.problem == InputProblem.PHOTO_CANT_ADD`.
  - `trackerErrorOrNull` maps `is Refused` to `TrackerError.InvalidTag`, as `InvalidInput` did.
  - Delete `InvalidInput` and the constants, and drop the journal `InvalidInput` branches.
  - Fix the four KDocs.
- [ ] **Step 4: Run the tests and watch them pass.**
  Run: `./gradlew :core:data:jvmTest :core:data:testAndroidHostTest :core:ui:jvmTest :core:sample:jvmTest :features:people:jvmTest :features:settings:jvmTest :features:journal:jvmTest --max-workers=2`
  Expected: BUILD SUCCESSFUL. `RefusalTextTest.everyProblemHasText` now covers the five new codes.
- [ ] **Step 5: Commit** "refactor(data): the last refusals are codes; InvalidInput removed".

### Task 2: core/ai reports codes

**Files:**
- Modify: `core/ai/.../OnDeviceAiException.kt`: `Reason` has no `userMessage`, and the exception's `message` is `reason.name`.
- Create: `core/ai/.../NanoSetupProblem.kt`. Modify: `NanoInitResult.kt` and the `NanoInitializer.kt` KDoc.
- Modify: `app/src/main/kotlin/com/lattice/ai/MlKitNanoInitializer.kt`: `toSetUpFragment` becomes `toSetUpProblem(): NanoSetupProblem`.
- Modify: `features/settings/.../SuggestionsViewModel.kt` and settings `strings.xml`.
- Create: `features/journal/.../text/AiText.kt`. Modify: journal `strings.xml`, `entry/read/EntryViewModel.kt` (`SuggestionCardState.Failed(message: UiText)`) and `SuggestionCard.kt`.
- Create: `features/journal/src/jvmTest/.../Resolve.kt` (a copy of people's pinned `english()` in the journal package) and `text/AiTextTest.kt`.
- Test: `SuggestionsViewModelTest`, `SuggestionsTest`

**Interfaces:**
- Produces: `enum class NanoSetupProblem { UNREACHABLE, NOT_AVAILABLE, NEEDS_UPDATE, BUSY, QUOTA_EXCEEDED, DOWNLOAD_FAILED }` and `NanoInitResult.Failed(val problem: NanoSetupProblem)`.
  - settings: `internal fun NanoSetupProblem.text(): UiText`. Strings `suggestions_setup_<lowercase code>` hold today's fragments word for word, for example UNREACHABLE → "on-device AI couldn't be reached. Try again later" and DOWNLOAD_FAILED → "the model download failed. Try again later".
  - journal: `internal fun OnDeviceAiException.Reason.text(): UiText`. Strings `suggestion_<lowercase reason>` hold the seven sentences word for word.

- [ ] **Step 1: Write the failing tests.**
  - `AiTextTest.everyReasonHasText` resolves every `Reason` to a non-blank sentence and asserts `"Suggestions only work while Lattice is open on screen."` for BACKGROUND_BLOCKED.
  - `SuggestionsViewModelTest.setupFailureReadsItsSentence` emits `NanoInitResult.Failed(NanoSetupProblem.NOT_AVAILABLE)` and expects the status text `"Couldn't set up suggestions: on-device AI isn't available on this phone"`.
  - Change `failedShowsReason` and `tryAgainAfterAFailedSetupRunsItAgain` to emit a code instead of `"no space"`.
  - `SuggestionsTest` compares `(card as Failed).message.english()`.
- [ ] **Step 2: Run the tests and watch them fail.**
  Run: `./gradlew :features:settings:jvmTest :features:journal:jvmTest --max-workers=2`
  Expected: the build fails to compile on `NanoSetupProblem` and `Reason.text`.
- [ ] **Step 3: Make the change.** Implement the Interfaces block. `MlKitNanoInitializer` keeps its mapping: its `else` branch becomes DOWNLOAD_FAILED, and each "couldn't be reached" site becomes UNREACHABLE. The card resolves `message.text()`.
- [ ] **Step 4: Run the tests and watch them pass.**
  Run: `./gradlew :core:ai:jvmTest :features:settings:jvmTest :features:journal:jvmTest :app:compileDebugKotlin --max-workers=2`
  Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** "refactor(ai): failures are codes, worded by journal and settings".

### Task 3: Journal view-model messages from resources

**Files:**
- Create: `core/data/.../util/Causes.kt`. Move `refusalText` from `features/people/.../text/RefusalText.kt` to `core/ui/.../text/RefusalText.kt` (public), and point people at it. Move `RefusalTextTest` with it, into core/ui's jvmTest.
- Modify: journal `strings.xml`, `photos/PhotoDraft.kt`, `entry/EditorDraft.kt`, `entry/EntryEditorViewModel.kt`, `checkin/CheckInViewModel.kt`, `checkin/CheckInUiState.kt`, `entry/read/EntryViewModel.kt`
- Modify (resolve once, as people's screens do): `EntryEditorScreen.kt`, `CheckInScreen.kt`, `entry/read/EntryScreen.kt`
- Test: `EntryEditorViewModelTest`, `EntryEditorPhotosTest`, `CheckInPhotosTest`, the check-in tests and the read-view tests that assert a message

**Interfaces:**
- Produces:
  - `inline fun <reified T : Throwable> Throwable.findCause(): T?` walks `cause` with an identity guard (`any { it === t }`), and returns the first `T`, the error itself included.
  - `fun Throwable.refusalText(fallback: UiText): UiText` uses it.
- State changes from `String` to `UiText`:
  - `EntryEditorUiState.error: UiText?` and `pendingErrors: Map<String, UiText>`.
  - Both check-in `error` fields become `UiText?`.
  - `EntryUiState.message: UiText?`.
  - `SETTLE_ERROR`, `PHOTO_ADD_ERROR` and `PHOTO_SAVING_ERROR` become `UiText` vals backed by strings.
- The strings, word for word:
  - "Couldn't save. Please try again."
  - "Couldn't delete. Please try again."
  - "Couldn't add this person. Please try again."
  - "Handle @%1$s is already taken"
  - "No details found."
  - "Pick a category."
  - "Saved to %1$s · %2$s"
  - "Saved to %1$s"
  - "This photo can't be added."
  - "Photos can't be changed while saving."
  - "Couldn't check whether your last save went through. Tap Save to check again."

  "Write something to remember." is already core/ui's `input_detail_blank`: the read view uses `InputProblem.DETAIL_BLANK.text()` instead of adding a second string. The category label (`SaveTarget.label`, a category name or `GIFT_IDEA`) stays a `String` argument (see the ruling below).

- [ ] **Step 1: Change the tests first.**
  - Message assertions compare `.english()`.
  - `EntryEditorViewModelTest.blankNameShowsItsRefusal` stays as is, with `.english()`.
  - Add `EntryViewModelTest.aWrappedRefusalOnSaveReadsAsTheRefusal`: a `PersonMemoryRepository` stub returns `DataResult.Error(AppError.DatabaseError.QueryError(Refused(InputProblem.DETAIL_BLANK)))`. Expect "Write something to remember.".
  - Add `CausesTest.findsAWrappedCauseAndStopsOnACycle`.
- [ ] **Step 2: Run the tests and watch them fail.**
  Run: `./gradlew :core:data:jvmTest :features:journal:jvmTest --max-workers=2`
  Expected: the build fails to compile (`english()` on a `String`, and `findCause` is unresolved).
- [ ] **Step 3: Make the change.**
  - `describe` becomes `Refused` → `problem.text()`, `HandleTaken` → the handle string, and anything else → the generic error. It isn't `suspend` any more.
  - The read view's save error is `throwable.refusalText(uiText(journal_could_not_save))`.
  - Each screen resolves its message once (`val messageText = state.message?.text()`) and passes the text on.
- [ ] **Step 4: Run the tests and watch them pass.**
  Run: `./gradlew :core:data:jvmTest :core:ui:jvmTest :features:people:jvmTest :features:journal:jvmTest --max-workers=2`
  Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** "refactor(journal): view-model messages from resources".

**Ruling:** `GIFT_IDEA` ("Gift idea") stays a Kotlin constant. It is the category name the model is given and that grounding matches, so translating it is a product decision, like the people chips in PR 2.

### Task 4: Settings finds wrapped refusals (#116, #118)

**Files:**
- Modify: `features/settings/.../text/ProblemText.kt` (`reasonText` uses `findCause`), `DataViewModel.kt` (the prepare-import error path), `daylio/DaylioImportViewModel.kt` (`userMessage`, `importFailed`)
- Test: `DataViewModelTest`, `DaylioImportViewModelTest`

- [ ] **Step 1: Write the failing tests.**
  - `DataViewModelTest.aWrappedRefusalReadsOnce` (#116): `prepareImport` returns `AppError.Unexpected(BackupFormatException(BackupProblem.DAMAGED_ZIP, …))`, with `BackupFormatException` from `BackupCodec.kt`. Expect the `data_refused` sentence, and assert the text doesn't contain `".."`.
  - `DaylioImportViewModelTest.aWrappedRefusalGoesBackToChoosingAFile` (#118): the import returns `QueryError(DaylioRefused(DaylioProblem.DAMAGED))`. Expect `DaylioImportState.Failed` with that problem's sentence.
- [ ] **Step 2: Run the tests and watch them fail.**
  Run: `./gradlew :features:settings:jvmTest --max-workers=2`
  Expected: both tests fail. The first shows the double period or the generic sentence; the second shows the mapping with a banner.
- [ ] **Step 3: Make the change.** Both paths look for the refusal with `findCause<BackupFormatException>()` and `findCause<AppError.ValidationError.DaylioRefused>()` / `findCause<DaylioFormatException>()`.
- [ ] **Step 4: Run the tests and watch them pass.** Run the command from Step 2. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** "fix(settings): wrapped refusals read as themselves (#116, #118)".

### Task 5: People leftovers, docs, full check

**Files:**
- Test: `features/people/src/jvmTest/.../CategoriesContentTest.kt` (#119 minor 2)
- Modify: the imports in the Kotlin files #119 changed (#119 minor 4); list them with `git diff --name-only 2bc1775 b4c3070 -- '*.kt'`
- Modify: `CLAUDE.md` (the UI "Screen text" bullet)

- [ ] **Step 1: Add the people content test.** `aMessageShowsInTheAddDialog` opens Add with `message = uiText(Res.string.input_category_taken)` (core/ui's `Res`) and asserts that "There is already a category with that name." is displayed. Run `./gradlew :features:people:jvmTest --max-workers=2` and expect it to pass; it covers code that already exists. Check it with a mutation: pass `null` as the dialog's `error`, see the test fail, then restore.
- [ ] **Step 2: Sort the imports.** Sort each import block that #119 left out of order. Change nothing else.
- [ ] **Step 3: Update CLAUDE.md.**
  - `InvalidInput` is gone. Every refusal is a code: `InputProblem`, worded in core/ui, with `refusalText` and `findCause` for cause chains.
  - core/ai reports `Reason` and `NanoSetupProblem`, worded by journal and settings.
  - Remove the "still hold Kotlin strings until #110 finishes" sentence.
- [ ] **Step 4: Run the full check.**
  - The CLAUDE.md Verification test list, without `lint` and `assembleDebug`.
  - Then `lint`, on its own.
  - Then `assembleDebug`, on its own.
  - Then the no-network-permission check.

  Expected: every one succeeds.
- [ ] **Step 5: Check on the S10.**
  - Install the debug APK.
  - Settings → Data → Import a `.bin` file. Expect "This file isn't a Lattice backup. Choose a Lattice export (.zip). Nothing was changed."
  - Open an entry. If "Find details" is on, save a detail and expect "Saved to …".
  - Delete any file you pushed.
- [ ] **Step 6: Commit** "docs: refusal codes everywhere; #110 done". The PR body says "Closes #110, closes #116, closes #117, closes #118".
