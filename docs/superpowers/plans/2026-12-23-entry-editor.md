# Entry editor redesign Implementation Plan (#165)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild the long-entry editor like the check-in: a Close / date-and-time / ⋮ header, the text box first with `@` suggestions and a "Shows as" preview, Mood and Photos cards, and a pinned Save with its error line, while the editor's check-in mode stays exactly as it is.

**Architecture:** The check-in's header row and its pinned error-plus-Save bar move to core/ui as `FormHeader` and `PinnedSaveBar`, and the check-in switches to them with no visible change. `EntryEditorContent` keeps its shared machinery (the text field state, draft cap, echo guard, pickers, dialogs, unknown-handle sheet) and branches its body: long entries get the new layout; check-in mode keeps today's `SubPageScaffold` body verbatim until #162 removes it. The back guard and the discard dialog move from `EntryEditorScreen` into `EntryEditorContent` (as the check-in's are), so Close and system Back share one path and can be tested.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (Material 3, `TextFieldState`), Compose UI tests on JVM.

**Spec:** `docs/superpowers/specs/2026-12-22-entry-view-and-editor-redesign-design.md`, the "Entry editor (long entries)" section, its editor inventory, "Build order and shared pieces" and "Left to the builder". The read view is done (#164).

## Global Constraints

- **Check-in mode is untouched:** with `state.isCheckIn`, the editor renders exactly as today (title "Edit check-in", Delete text button in the top bar, faces, energy chips, display-only trackers, "With …" line, "Note" label, Save at the bottom of the scroll). #162 removes it later. Do not restyle it.
- **The check-in screen looks and behaves the same** after switching to `FormHeader` and `PinnedSaveBar`; its tags `checkin-close`, `checkin-save`, `checkin-error` are kept; `CheckInContentTest` passes unchanged.
- Kept for the editor: tags `entry-text`, `entry-date`, `entry-time`, `entry-date-picker`; `editor_draft`, `editor_seeded`, `editor_saving`; the draft cap (`editorTextCap`), the echo guard (`SentText`), token highlighting, read-only while saving or settling; the pickers and their locking; the unknown-handle sheet; the save moment; `onSaved`/`onDeleted`/`onDone` navigation; leaving when the entry is gone.
- Faces only through core/ui; no literal colours; spacing from `Spacing` (the 56 dp minimum Save height is the existing value, moved as is).
- Screen text in compose resources. New journal strings: `more_options` "More options", `editor_shows_as` "Shows as:". The placeholder reuses `composer_placeholder` ("Write something…").
- Read today only through the view model's `today()` (it uses `AppClock`).
- House rules for the builder: Gradle in the foreground, one invocation per call, `--max-workers=2`, `./gradlew --stop` after each; never bypass commit signing; no push, no `gh`, no devices. Watch each new test fail before implementing (red, then green), and say so in the report if one can't. Commit after each task with the message given.

## Review Focus

1. **An `@` pick that would push the draft past its cap:** the pick inserts nothing (the composer's rule), never a truncated handle. Test in Task 4.
2. **The cursor in the middle of an `@word`** ("@sa|m and more"): the pick replaces the whole word, not just up to the cursor, and leaves one space after the handle. Test in Task 4.
3. **System Back and Close disagree:** both must ask "Discard changes?" when dirty and leave when clean, including after a save (`saved` never asks). Tests in Task 3.
4. **The check-in switch changes something visible** (padding, elevation, tags): `CheckInContentTest` must pass unchanged. Task 2.
5. **A long text hides Save:** with 200 lines, `editor-save` is still displayed. Test in Task 4.

---

### Task 1: `FormHeader` and `PinnedSaveBar` in core/ui

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/FormHeader.kt`, `.../components/PinnedSaveBar.kt`
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/components/FormHeaderTest.kt`, `PinnedSaveBarTest.kt`

**Interfaces:**
- Produces:
  - `@Composable fun FormHeader(closeText: String, onClose: () -> Unit, modifier: Modifier = Modifier, closeModifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {})`: today's check-in header row (`padding(horizontal = Spacing.screen, vertical = Spacing.tight)`, a `TextButton` with `closeText` and `closeModifier`, `Spacer(weight(1f))`, then `trailing`).
  - `@Composable fun PinnedSaveBar(saveText: String, enabled: Boolean, onSave: () -> Unit, modifier: Modifier = Modifier, error: String? = null, errorModifier: Modifier = Modifier, saveModifier: Modifier = Modifier)`: today's check-in bottom: the error `Text` (error colour, `fillMaxWidth().padding(horizontal = Spacing.screen)`, then `errorModifier`) when `error != null`, then the `Surface(color = background, tonalElevation = 2.dp)` holding the full-width `Button` (`padding(horizontal = Spacing.screen, vertical = Spacing.item).heightIn(min = 56.dp)`, then `saveModifier`).

- [ ] **Step 1: Write the failing tests:** `FormHeaderTest.closeCallsOnCloseAndTrailingShows` (tap "Close" → counter 1; a trailing `Text("22:10")` exists). `PinnedSaveBarTest.errorShowsAboveSaveAndDisabledSaveDoesNothing` (error "Couldn't save" exists and its top < Save's top; `enabled = false` → `assertIsNotEnabled()`, a click records nothing; `enabled = true` → a click records 1).
- [ ] **Step 2: Run** `./gradlew :core:ui:jvmTest --tests "*FormHeaderTest*" --tests "*PinnedSaveBarTest*"`; expect compile failure.
- [ ] **Step 3: Implement** both, lifting the code from `CheckInContent` (`features/journal/.../checkin/CheckInScreen.kt`, the header `Row` and the error + `Surface` block).
- [ ] **Step 4: Run** the same; expect PASS.
- [ ] **Step 5: Commit** `feat(ui): FormHeader and PinnedSaveBar from the check-in (#165)`.

### Task 2: The check-in uses them

**Files:**
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/checkin/CheckInScreen.kt`

**Interfaces:**
- Consumes: `FormHeader`, `PinnedSaveBar` (Task 1).

- [ ] **Step 1: Replace** the header `Row` with `FormHeader(closeText = stringResource(Res.string.checkin_close), onClose = ::requestClose, closeModifier = Modifier.testTag("checkin-close")) { Column(horizontalAlignment = Alignment.End) { …the two existing Texts… } }`, and the error + Save block with `PinnedSaveBar(saveText = stringResource(Res.string.save), enabled = state.canSave, onSave = onSave, error = state.error?.text(), errorModifier = Modifier.testTag("checkin-error"), saveModifier = Modifier.testTag("checkin-save"))`.
- [ ] **Step 2: Run** `./gradlew :features:journal:jvmTest --tests "*checkin*"`; expect PASS with no test changed.
- [ ] **Step 3: Commit** `refactor(journal): the check-in uses the shared header and Save bar (#165)`.

### Task 3: The editor's state, back guard and check-in-mode split

**Files:**
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/entry/EntryEditorViewModel.kt`, `EntryEditorScreen.kt`
- Test: `features/journal/src/jvmTest/kotlin/com/lattice/features/journal/entry/EntryEditorViewModelTest.kt`, new `EntryEditorContentTest.kt`, and `EntryEditorFieldTest.kt` (its `show` harness follows the parameter change)

**Interfaces:**
- Produces on `EntryEditorUiState`: `people: List<PersonSummary> = emptyList()` (every person, archived included, from `PeopleRepository.people()`, as the composer reads them), `names: Map<String, String> = emptyMap()` (from `JournalRepository.handleNames()`), `today: LocalDate = LocalDate(1970, 1, 1)` (from `today()`, set on load and on each resume via a new `fun refreshToday()` the screen calls on `ON_RESUME`).
- `EntryEditorContent` changes: `onBack` is renamed `onClose` (leave now); the content owns the discard guard: `NavigationBackHandler(isBackEnabled = state.isDirty && !state.deleted && !state.saved)` and a Close that asks when dirty, showing today's `ConfirmDialog` (`discard_title`, `discard_text`, `discard`, `keep_editing`); confirm → `onClose()`. `EntryEditorScreen` drops its own guard and passes `onClose = onDone`.
- The body branches: `if (state.isCheckIn) CheckInModeEditor(...)` (today's `SubPageScaffold` body for check-ins, moved verbatim, its back arrow calling the same guard) else `LongEntryEditor(...)` (Task 4; until then the old long-entry branch, moved verbatim). The date and time pickers, the delete confirmation and the unknown-handle sheet stay in `EntryEditorContent`, shared.

- [ ] **Step 1: Write the failing tests:**
  - `EntryEditorViewModelTest.loadsPeopleNamesAndToday`: with a person "Sam"/"sam" created, after `load(null, null, null)`: `state.people.map { it.handle } == listOf("sam")`, `state.names == mapOf("sam" to "Sam")`, `state.today == LocalDate(2026, 12, 4)` (the test clock's day; use the file's clock).
  - `EntryEditorContentTest.closeWithoutChangesLeaves`: a loaded, clean long entry (`baseline` equal to the form) → tap `editor-close` (tag on Close; for now on the old top bar's back via the shared guard: assert through `onClose` count 1 and no "Discard changes?").
  - `EntryEditorContentTest.closeWithChangesAsksFirst`: dirty (text differs from `baseline`) → tap close → "Discard changes?" shown, `onClose` count 0; tap `confirm-delete` (ConfirmDialog's confirm tag) → count 1.
  - `EntryEditorContentTest.checkInModeIsUnchanged`: `isCheckIn = true` → "Edit check-in" and "Note" exist; `editor-close` does not.
- [ ] **Step 2: Run** `./gradlew :features:journal:jvmTest --tests "*EntryEditor*"`; expect the new tests to fail.
- [ ] **Step 3: Implement** as in Interfaces. For the clean/dirty tests to target `editor-close` before Task 4 builds the header, tag the long-entry branch's back control `editor-close` now (Task 4's `FormHeader` Close takes the same tag).
- [ ] **Step 4: Run** the same; expect PASS (all editor tests, the field tests included).
- [ ] **Step 5: Commit** `refactor(journal): the editor owns its back guard; check-in mode split out (#165)`.

### Task 4: The long-entry layout

**Files:**
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/entry/EntryEditorScreen.kt`, `features/journal/src/commonMain/composeResources/values/strings.xml`
- Test: `features/journal/src/jvmTest/kotlin/com/lattice/features/journal/entry/EntryEditorContentTest.kt`

**Interfaces:**
- Consumes: `FormHeader`, `PinnedSaveBar` (Task 1); `state.people/names/today` (Task 3); core/ui `atWord`, `peopleMatching`, `PersonSuggestionRows`, `SectionCard`, `tokenText`; core/data `renderTokens`; journal `formatEntryDate(date, today)`, `formatTime`, `editorDraftEncodedLength`, `DRAFT_TEXT_CAP`.

**Layout** (`LongEntryEditor`), a `Column(fillMaxSize().imePadding())`:
1. `FormHeader(closeText = checkin_close ("Close"), onClose = guarded close, closeModifier = testTag("editor-close"))` with trailing: two `AssistChip`s (date `formatEntryDate(local.date, state.today)`, tag `entry-date`; time `formatTime`, tag `entry-time`), enabled `!timeLocked`, opening today's pickers; then, only when `!state.isNew`, an `IconButton` (`LatticeIcons.More`, content description `more_options`, tag `editor-more`) with a `DropdownMenu` holding "Delete" (tag `editor-delete`) → today's delete `ConfirmDialog`.
2. A scrolling `Column(weight(1f).verticalScroll(...).padding(horizontal = Spacing.screen), spacedBy(Spacing.screen))`:
   - The `OutlinedTextField` as today but with `placeholder = { Text(composer_placeholder) }` instead of the label, `supportingText` the token hint, `fillMaxWidth()`, tag `entry-text`.
   - `@` suggestions directly under it: `val at = atWord(field)`; when not `saving`/`settling` and `at != null`, `PersonSuggestionRows(peopleMatching(state.people, at.prefix), onPick = …)`. The pick re-reads `atWord(field)` at tap time, builds the insert `@${person.handle}` plus a space only when the character at `word.end` is not already whitespace (end of text counts as needing the space), over `word.start until word.end`, and inserts only if `editorDraftEncodedLength(proposed, state.mood, state.occurredAt) <= maxOf(DRAFT_TEXT_CAP, editorDraftEncodedLength(field.text, state.mood, state.occurredAt))`, via `field.edit { replace(word.start, word.end, insert); selection = TextRange(word.start + insert.length) }` (the composer's pattern, minus its doubled space before following text; the cursor then sits after the handle, or after its added space; `edit {}` bypasses the input transformation, so the cap is checked here).
   - "Shows as" preview: `val shown = remember(state.text, state.names) { renderTokens(state.text, state.names) }`; when `shown.tokens.isNotEmpty()`, a muted `bodyMedium` `Text(buildAnnotatedString { append(stringResource(editor_shows_as)); append(' '); append(tokenText(shown)) })`, tag `editor-shows-as`.
   - `SectionCard(title = null)` holding a `Row` ("Mood (optional)" `titleSmall`, weight 1; `TextButton` Clear enabled when `state.mood != null`, tag `editor-clear-mood`) then today's `MoodGrid(mood, onChange = onMood)`.
   - `SectionCard(title = stringResource(photos))` holding today's `PhotoRow(...)` unchanged.
3. `PinnedSaveBar(saveText = save, enabled = state.canSave, onSave = { focus.clearFocus(); keyboard?.hide(); onSave() }, error = state.error?.text(), errorModifier = testTag("editor-error"), saveModifier = testTag("editor-save"))`.

- [ ] **Step 1: Write the failing tests** in `EntryEditorContentTest` (a long entry, loaded, `today = LocalDate(2026, 12, 22)`, `occurredAt` 2026-12-04 09:05 UTC):
  - `headerShowsDateTimeAndMenuOnlyWhenEditing`: `entry-date` shows "Fri 4 Dec", `entry-time` "09:05"; `isNew = true` → no `editor-more`; `isNew = false` → `editor-more` → `editor-delete` → "Delete this entry?" → confirm → `onDelete` called once.
  - `atSuggestionReplacesTheWholeWord`: `people = listOf(PersonSummary(7, "Sam Lee", "sam", null))`; type "Lunch @sa" into `entry-text`; tap the node with text "Sam Lee  @sam"; field text is "Lunch @sam ".
  - `atSuggestionMidWordReplacesTheWholeWordAndKeepsTheRest`: field "@sam and more" with the cursor after "@sa" (`performTextInputSelection(TextRange(3))`); pick Sam → text is exactly "@sam and more" (one space: no trailing space is added when whitespace already follows the word) and the cursor is at 4.
  - `anAtPickOverTheCapInsertsNothing`: text near `DRAFT_TEXT_CAP` (build it like `EntryEditorFieldTest.aLargePasteIsCutToTheEncodedDraftBudget`) ending in "@sa"; pick → text unchanged.
  - `showsAsAppearsOnlyWithTokens`: text "Coffee with @sam", `names = mapOf("sam" to "Sam Lee")` → `editor-shows-as` contains "Coffee with Sam Lee"; text "Plain" → no `editor-shows-as`.
  - `saveStaysOnScreenWithALongText`: text of 200 lines → `editor-save` `assertIsDisplayed()`.
  - `errorShowsAboveSave`: `error = UiText.Raw("Couldn't save")` (or the project's equivalent) → `editor-error` exists.
  - Update `closeWithoutChangesLeaves` / `closeWithChangesAsksFirst` if needed (same tag).
- [ ] **Step 2: Run** `./gradlew :features:journal:jvmTest --tests "*EntryEditorContentTest*"`; expect failures.
- [ ] **Step 3: Implement** the layout and the two strings.
- [ ] **Step 4: Run** `./gradlew :features:journal:jvmTest`; expect PASS (whole module).
- [ ] **Step 5: Commit** `feat(journal): redesigned entry editor (#165)`.

### Task 5: Module checks and docs

- [ ] **Step 1: Run** `./gradlew :features:journal:compileCommonMainKotlinMetadata :core:ui:compileCommonMainKotlinMetadata`; expect BUILD SUCCESSFUL.
- [ ] **Step 2: Run** `./gradlew :core:ui:jvmTest`; expect PASS.
- [ ] **Step 3:** In `CLAUDE.md`, add `FormHeader` (a Close text button and a trailing slot) and `PinnedSaveBar` (an optional error line over a pinned full-width Save) to core/ui's components list, and update the journal line's `EntryEditorDestination + editor` description (header with date/time chips and ⋮ Delete, `@` suggestions, "Shows as" preview, Mood and Photos cards, pinned Save; check-in mode unchanged until #162). Commit `docs: CLAUDE.md for the new editor (#165)`.
