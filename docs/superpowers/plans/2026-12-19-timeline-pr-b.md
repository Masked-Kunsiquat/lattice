# Timeline PR (b) Implementation Plan: the composer and its lighter save moment

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Logging happens at the bottom of the timeline:
- a composer pinned above the bottom navigation (five faces, a "Write something…" box, ↗ to the full editor, ➤ to save) saves an entry in place;
- a lighter save moment follows: the new row animates in, a short true line shows above the composer, and the one-time reminder offer appears as a small card.

**Architecture:**
- **Composer state:** a new `ComposerViewModel` (`features/journal/.../timeline/composer/`) owns the composer's state, its saved-state draft, its save marker, the "new person?" prompts and the moment's data. It reuses the editor's `SaveMarker`, `JournalRepository.saveEntry` / `findSaved` / `unknownHandles`, and `SaveMoments.build`.
- **Composer UI:** `Composer` (the bar) and `ComposerMoment` (the line and the offer card) replace PR (a)'s `FaceBar` in `TimelineContent`.
- **Shared pieces:** search's `@` suggestions (`atWord`, the person matching, the suggestion rows) move to `core/ui` so search and the composer share them. The editor's unknown-handles sheet moves to its own file so the timeline can show it.
- **↗:** the composer opens `EntryEditorDestination(text = …, face = …)`. The editor starts a new entry from them, and its own draft rules take over.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (foundation `TextFieldState`, `LazyColumn.animateItem`, Material 3 `SwipeToDismissBox`), Room KMP, Koin, kotlinx-serialization.

**Spec:** `docs/superpowers/specs/2026-12-17-timeline-redesign-design.md`, goals 5 and 6, with `docs/superpowers/specs/2026-12-17-save-moment-design.md` (#125) for the moment's line and offer. Goals 1–4 shipped in PR (a) (#144).

**Branch:** `feature/timeline-composer`, cut from `main` once #144 is merged (or from `feature/timeline-rows` and retargeted after; the repo merges with merge commits, so nothing needs rebasing).

## Global Constraints

- **Rules (CLAUDE.md):**
  - AppClock only: "now" for a composer save.
  - A mention is never contact: the composer writes an ENTRY, never `entry_contacts`.
  - The text is the source of truth: tokens are derived on save as for every entry.
  - Repositories return `DataResult` and rethrow `CancellationException`.
  - Copy never says "causes" or "makes you". No literal colours; `Spacing`, not literal dp. Screen text goes in compose resources, counts are `<plurals>`. Icons come from `LatticeIcons`.
- **Not in the composer:** no photos, no energy, no trackers, no "with" people. No editing or deleting saved entries from it.
- **Never a debt:** the line never says "you missed"; a run is mentioned only while it's going (the existing `MomentLine` already guarantees this).
- **Unchanged:** the "Check in" launcher shortcut, the digest's Today action, the check-in screen and the editor's full-screen moment.
- **Never log** composer text, handles or names.
- **Size:** under ~100 changed files.

## Rulings made in this plan (for the owner to check)

1. **Its own view model:** the spec says the composer's draft is "mirrored into the timeline view model's `SavedStateHandle`". The plan gives the composer its own `ComposerViewModel` on the same destination, with its own `SavedStateHandle`, so `TimelineViewModel` stays a read model. The saved state survives a background kill the same way.
2. **"New person?" prompts after a kill:** the editor's prompts don't actually survive a kill: a restored editor finds its save and closes. The composer keeps its draft until the prompts are answered, so a restored composer whose save landed runs `unknownHandles` on the kept text again and asks again. If the draft was over `DRAFT_TEXT_CAP` and wasn't kept, it clears without asking.
3. **The editor keeps its own prompt logic** in this PR. Only the sheet (`UnknownHandlesSheet`) and the error wording (`personAddError`) move to shared files. The composer's add/skip/dismiss is the same short logic, written against its own state. A follow-up issue moves both onto one helper, which avoids reworking the editor's 33 test references here.
4. **↗'s route:** `EntryEditorDestination(id: Long? = null, text: String? = null, face: Face? = null)`. A restored editor draft wins over them, as it wins over the database today. The editor's baseline stays empty, so the handed text counts as a change: Back asks before discarding it.
5. **"Its face grows in":** PR (a) gave rows a mood bar, not a face. The new row fades and slides in (`animateItem`), and its mood bar grows to full height. With reduced motion, nothing moves.
6. **The moment's timing:** it starts once the save is done, after any prompts are answered (as in the editor). The line stays for `COMPOSER_LINE_MS` = 2,000 ms, or the accessibility manager's recommended time if that's longer. It's a polite live region, so TalkBack reads it.
7. **The offer card:** "Remind me" and "Not now" act as in `MomentOverlay` (Remind me also asks for notification access). Swiping the card away counts as "Not now", and it never asks again. A kill while the card is up drops it, and the next composer or editor save offers again (the offer was never answered).
8. **With the keyboard open,** the composer keeps its faces row (the spec leaves this to the builder; the simplest choice). The timeline's column takes `imePadding()`, so the composer and the suggestions sit above the keyboard.
9. **Locked states:** while a save runs, while a restored save is being checked, and while prompts are up, the box, the faces, ↗ and ➤ are disabled.

## Review Focus

1. **A kill during a save, then a return:** never two entries. A save that landed asks about unknown handles again (ruling 2), then clears; one that didn't land keeps the text unlocked. *Tests: Task 3, `aRestoredSaveThatLandedAsksAgain`, `aRestoredSaveThatLandedClears`, `aRestoredSaveThatNeverLandedKeepsTheText`.*
2. **A double tap on ➤, or typing while a save runs:** one entry, and the typed text isn't lost into a cleared box. *Tests: Task 3, `aSecondSendDuringASaveIsIgnored`, `editsAreIgnoredWhileSaving`.*
3. **A face, then the text deleted:** the face clears and ➤ is disabled. Whitespace-only text can't be sent. *Tests: Task 3, `clearingTheTextClearsTheFace`, `blankTextCannotBeSent`.*
4. **↗ with long text** (a 20,000-character paste) opens the editor with all of it. ↗ during a save or prompts does nothing. *Tests: Task 2, `aLongHandedTextArrivesWhole`; Task 4, `theOpenButtonIsDisabledWhileSaving`.*
5. **The keyboard on the S10:** the composer, the suggestion rows and the newest row stay visible above it. A row saved with the keyboard up scrolls into view. *Check: Task 5's device step.*

---

### Task 1: Shared pieces in core/ui (suggestions, icons)

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/PersonSuggestions.kt`
- Create: `core/ui/src/commonMain/composeResources/drawable/send.xml`, `open_in_full.xml` (via `python -I tools/fetch_icons.py core/ui/src/commonMain/composeResources/drawable send open_in_full`)
- Modify: `core/ui/.../icons/LatticeIcons.kt`, `core/ui/src/jvmTest/.../icons/LatticeIconsTest.kt` (two entries, file count +2)
- Modify: `features/journal/.../search/SearchScreen.kt`, `search/SearchViewModel.kt` (use the moved pieces; delete their copies)
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/components/PersonSuggestionsTest.kt`

**Interfaces:**
- Produces:
  - `data class AtWord(val start: Int, val end: Int, val prefix: String)`
  - `fun atWord(textState: TextFieldState): AtWord?`
  - `fun peopleMatching(people: List<PersonSummary>, prefix: String, limit: Int = 5): List<PersonSummary>`
  - `@Composable fun PersonSuggestionRows(people: List<PersonSummary>, onPick: (PersonSummary) -> Unit, modifier: Modifier = Modifier)`: one row per person, "Name  @handle", a `Column`, not lazy.
  - `LatticeIcons.Send`, `LatticeIcons.OpenInFull`.
- Search keeps its own pick (remove the word, add a person chip). `SearchViewModel.suggestPeople(prefix)` becomes `peopleMatching(state.value.people, prefix)`.

- [ ] **Step 1: Write the failing tests** in `PersonSuggestionsTest`:
  - `atWordIsTheWordAtTheCursor`: `"hi @no"` with the cursor at 6 gives `AtWord(3, 6, "no")`; `"hi @"` gives null; `"a@b"` gives null; the cursor at 1 in `"@noor x"` gives `AtWord(0, 5, "noor")`.
  - `peopleMatchHandleOrAWordOfTheName`: Mira Calder (`mira`), Mike Ross (`mike`) and Sam Ito (`sam`) give `["Mira Calder", "Mike Ross"]` for `"mi"` and `["Sam Ito"]` for `"ito"`; `""` gives empty.
  - `livePeopleComeFirst`: archived Mia before live Mira gives `[Mira, Mia]`.
  - `atMostFive`: 7 matches give 5.
  - `aPickedRowCallsBack`: a compose test; clicking "Mira Calder  @mira" calls `onPick` with Mira.

  Move the matching cases out of `SearchViewModelTest.suggestPeople…` into these tests. Keep one search test showing the VM uses its people list.
- [ ] **Step 2: Run** `./gradlew --max-workers=2 :core:ui:jvmTest --tests '*PersonSuggestionsTest*'`. Expected: FAIL (unresolved `atWord`, `peopleMatching`, `PersonSuggestionRows`).
- [ ] **Step 3:** Move `AtWord` / `atWord` from `SearchScreen.kt` and the matching from `SearchViewModel.suggestPeople` into `PersonSuggestions.kt` unchanged in behaviour. Add `PersonSuggestionRows` (rows padded `Spacing.item`, `bodyLarge`, each `clickable`). Search's suggestion rows render through it. Fetch the two icons and add their getters and test entries.
- [ ] **Step 4: Run** `./gradlew --max-workers=2 :core:ui:jvmTest :features:journal:jvmTest`. Expected: PASS, including `SearchContentTest` and `LatticeIconsTest`.
- [ ] **Step 5: Commit** `refactor(ui): @ suggestions move to core/ui for search and the composer (#129)`.

### Task 2: The editor starts from handed text and a face (↗)

**Files:**
- Modify: `features/journal/.../JournalNavigation.kt` (`EntryEditorDestination`, `entryEditorScreen`)
- Modify: `features/journal/.../entry/EntryEditorScreen.kt`, `entry/EntryEditorViewModel.kt`
- Test: `features/journal/src/jvmTest/.../entry/EntryEditorViewModelTest.kt`, `NavOptionsTest.kt` (route round trip)

**Interfaces:**
- Produces:
  - `data class EntryEditorDestination(val id: Long? = null, val text: String? = null, val face: Face? = null)`
  - `EntryEditorViewModel.load(id: Long?, startText: String? = null, startFace: Face? = null)`
  - `EntryEditorScreen(id, onSaved, onDone, …, startText: String? = null, startFace: Face? = null)`
- Consumed by Task 4 (↗).

- [ ] **Step 1: Write the failing tests:**
  - `aNewEntryStartsFromHandedText`: `load(null, "Walked @sam", Face.GOOD)` gives `text == "Walked @sam"`, `mood == Mood(Face.GOOD.valence, null)` and `isDirty == true`.
  - `aRestoredDraftWinsOverHandedText`: with `EDITOR_DRAFT_KEY` holding `EditorDraft.of("kept", null, now)`, `load(null, "handed", Face.GREAT)` gives `text == "kept"` and `mood == null`.
  - `handedTextIsIgnoredForAnExistingEntry`: `load(id, "handed", Face.BAD)` shows the stored entry.
  - `aLongHandedTextArrivesWhole`: in `NavOptionsTest`, using its `withNav` host. Navigating to `EntryEditorDestination(text = "a".repeat(20_000), face = Face.MEH)` and reading `currentBackStackEntry!!.toRoute<EntryEditorDestination>()` gives the same text and face.
- [ ] **Step 2: Run** `./gradlew --max-workers=2 :features:journal:jvmTest --tests '*EntryEditorViewModelTest*' --tests '*NavOptionsTest*'`. Expected: FAIL (no `startText` parameter or route fields).
- [ ] **Step 3: Implement.** For a new entry, `load` uses `draft?.text ?: startText ?: ""` and the draft's mood, else `startFace?.let { Mood(it.valence, null) }`; the baseline stays empty. `entryEditorScreen` reads the route's `text` and `face` and passes them to the screen, which passes them to `load`.
- [ ] **Step 4: Run** the Step 2 command. Expected: PASS. Then run `:features:journal:jvmTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(journal): the editor can start from text and a face (#129)`.

### Task 3: ComposerViewModel

**Files:**
- Create: `features/journal/.../timeline/composer/ComposerViewModel.kt`, `timeline/composer/ComposerDraft.kt`
- Create: `features/journal/.../entry/PersonAddError.kt` (moved `describe` from the editor, as `internal fun personAddError(e: Throwable): UiText`; the editor calls it)
- Modify: `features/journal/.../di/JournalKoinModule.kt` (`viewModelOf(::ComposerViewModel)`), `JournalKoinModuleTest`
- Test: `features/journal/src/jvmTest/.../timeline/composer/ComposerViewModelTest.kt` (set up like `EntryEditorViewModelTest`: in-memory DB, `FixedAppClock`, `SavedStateHandle`, `SaveMoments` with `InMemoryReminderSettings`, `TestViewModels`)

**Interfaces:**
- Consumes: `SaveMarker`, `DRAFT_TEXT_CAP`, `SETTLE_ERROR` (entry/EditorDraft.kt); `SaveMoments.build`, `remindMe`, `notNow`, `today`; `JournalRepository.saveEntry`, `findSaved`, `unknownHandles`; `PeopleRepository.people()`, `create`.
- Produces:
  - `const val COMPOSER_DRAFT_KEY = "composer_draft"`, `const val COMPOSER_SAVING_KEY = "composer_saving"`
  - `@Serializable data class ComposerDraft(val text: String, val face: String?)`, with `encode()` and `decode()` as `EditorDraft` has
  - `data class ComposerUiState(text: String = "", face: Face? = null, saving: Boolean = false, settling: Boolean = false, pendingNewPeople: Set<String> = emptySet(), addingHandles: Set<String> = emptySet(), pendingErrors: Map<String, UiText> = emptyMap(), error: UiText? = null, moment: MomentUi? = null, newestSaved: Long? = null, generation: Int = 0, people: List<PersonSummary> = emptyList())`, with `val canSend` (text not blank, and not saving, settling or prompting; or settling with a failed check, which ➤ retries) and `val locked` (saving, settling, or prompts pending)
  - `ComposerViewModel(journal, people: PeopleRepository, clock, savedState: SavedStateHandle, moments: SaveMoments)` with `state: StateFlow<ComposerUiState>`, `setText(String)`, `tapFace(face: Face): Boolean` (returns false when the box is blank, so the screen opens the check-in instead), `send()`, `handOff(): Pair<String, Face?>` (returns and clears, for ↗), `addPerson(handle, name)`, `skipPerson(handle)`, `dismissPending()`, `momentShown()`, `remindMe()`, `notNow()`, `internal var createPerson` (test seam, as in the editor)
  - `generation` goes up whenever the view model replaces the text (a clear after a save, ↗, a restore), so the screen resets its `TextFieldState` to `text` then.

- [ ] **Step 1: Write the failing tests** (each asserts on `vm.state.value` and the database):
  - `sendSavesAnEntryNow`: `setText("  Tea with @sam  ")`, `tapFace(Face.GOOD)`, `send()`. One entry: kind ENTRY, text `"Tea with @sam"`, valence `Face.GOOD.valence`, `occurredAt == now`, its mention derived, no `entry_contacts` row.
  - `aFaceTapWithABlankBoxOpensTheCheckIn`: `tapFace(Face.BAD)` with `text == ""` returns false and leaves `face == null`.
  - `tappingTheFaceAgainClearsIt`: `setText("x")`, `tapFace(GOOD)` twice gives `face == null`.
  - `clearingTheTextClearsTheFace`: text "x", face GOOD, then `setText("")` gives `face == null` and `canSend == false`.
  - `blankTextCannotBeSent`: `setText("   ")`, `send()` saves nothing.
  - `aSecondSendDuringASaveIsIgnored`: the journal's save is suspended (a repository subclass or a gate on the DB); `send()` twice gives one entry.
  - `editsAreIgnoredWhileSaving`: while the save is suspended, `setText("more")` and `tapFace(GREAT)` change nothing.
  - `afterASaveTheBoxClearsAndTheMomentIsBuilt`: after `send()`, `text == ""`, `face == null`, `generation` has gone up, `newestSaved == <id>`, `moment != null`, and both saved-state keys are gone.
  - `theDraftSurvivesAKill`: `setText("half")`, `tapFace(MEH)`. A new VM on the same `SavedStateHandle` gives `text == "half"` and `face == MEH`.
  - `aDraftOverTheCapIsNotKept`: text whose encoded draft exceeds `DRAFT_TEXT_CAP` leaves the last draft that fit, matching the editor.
  - `aFailedSaveKeepsTheTextAndSaysSo`: a failing repository (closed DB, or a `saveEntry` returning `DataResult.Error`) keeps the text and face, sets `error == uiText(Res.string.message_could_not_save)`, unlocks, and restores the previous marker.
  - `anUnknownHandleAsksBeforeClearing`: send `"with @newbie"`. `pendingNewPeople == setOf("newbie")`, the text is still shown, `locked`, and no moment yet. `addPerson("newbie", "Newbie")` creates the person, then the box clears and the moment builds.
  - `dismissingThePromptsClears`: `dismissPending()` clears, keeping the entry and creating no person.
  - `aRestoredSaveThatLandedClears`: save once; a new VM on the same handle (both keys still set, the text without unknown handles) settles and clears with no second entry.
  - `aRestoredSaveThatLandedAsksAgain`: as above, with `@newbie` in the kept draft. It gives `pendingNewPeople == setOf("newbie")`.
  - `aRestoredSaveThatNeverLandedKeepsTheText`: a marker with no matching entry unlocks, keeps the draft, and removes the marker.
  - `aFailedCheckStaysLockedAndSendChecksAgain`: `findSaved` fails, so `settling`, `error == SETTLE_ERROR` and `canSend`. `send()` checks again and adds no entry.
  - `handOffReturnsAndClears`: `setText("long")`, `tapFace(GOOD)`, then `handOff()` gives `"long" to GOOD`, and the state and saved-state draft are cleared.
- [ ] **Step 2: Run** `./gradlew --max-workers=2 :features:journal:jvmTest --tests '*ComposerViewModelTest*'`. Expected: FAIL (no `ComposerViewModel`).
- [ ] **Step 3: Implement.** Follow `EntryEditorViewModel.save` / `lookUpSave` / `settleInterruptedSave` for the marker:
  - **The marker** is `SaveMarker(startedMs, text.hashCode(), valence, occurredAtMs = now)`, looked up with `EntryKind.ENTRY`.
  - **The draft** is mirrored on every change while unlocked, and also while prompts are pending. It's removed only when the box clears. A restore with a marker runs `findSaved`; if found, it runs `unknownHandles(draft.text)` when a draft was kept.
  - **The moment:** `moments.build(id, face, photo = null, at = now)` once the box clears; `momentShown()` sets `moment = null`.
  - **People:** from `people.people()`, collected into the state.
- [ ] **Step 4: Run** the Step 2 command, then `:features:journal:jvmTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(journal): the composer's view model: save in place, draft, duplicate guard, prompts (#129)`.

### Task 4: The composer on the timeline

**Files:**
- Create: `features/journal/.../timeline/composer/Composer.kt`
- Create: `features/journal/.../entry/UnknownHandlesSheet.kt` (moved from `EntryEditorScreen.kt`, now `internal`)
- Modify: `timeline/TimelineScreen.kt` (`FaceBar` removed; `Composer` in its place; `imePadding()` on the column; the sheet; `TimelineScreen(onFace, onOpenEditor: (String, Face?) -> Unit, onOpen, onSearch, notifications)`), `JournalNavigation.kt` (`timelineScreen` takes `onOpenEditor` and `notifications`), `shared/.../App.kt` (↗ navigates to `EntryEditorDestination(text = t, face = f)`; passes `notifications`)
- Modify: `features/journal/src/commonMain/composeResources/values/strings.xml`: `composer_placeholder` "Write something…", `composer_send` "Save entry", `composer_open` "Open in the full editor". Remove `timeline_how_are_you` and `timeline_write` only if nothing else uses them (the check-in and the editor still do, so keep both).
- Test: `features/journal/src/jvmTest/.../timeline/composer/ComposerTest.kt`, and update `TimelineScreenTest` / `PhotoDisplayTest` call sites.

**Interfaces:**
- Consumes: Task 1 (`atWord`, `peopleMatching`, `PersonSuggestionRows`, the icons), Task 2 (`EntryEditorDestination(text, face)`), Task 3 (`ComposerUiState` and the VM's functions).
- Produces:
  - `@Composable internal fun Composer(state: ComposerUiState, textState: TextFieldState, onFace: (Face) -> Unit, onSend: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier)`
  - `@Composable internal fun rememberComposerText(state: ComposerUiState, onText: (String) -> Unit): TextFieldState`: starts from `state.text`, sends each edit to `onText`, and resets to `state.text` on each new `generation`.
  - `TimelineContent` gains `composer: @Composable () -> Unit` and `moment: @Composable () -> Unit = {}` slots, so its existing tests pass `{}`.

- [ ] **Step 1: Write the failing tests** in `ComposerTest` (compose tests on `Composer` with a fixed state):
  - `sendIsDisabledForBlankText`: the node with content description "Save entry" `assertIsNotEnabled()` for `""` and `"  "`, and enabled for `"x"`.
  - `theFacesAreColouredAndSelectable`: with text and `face = GOOD`, the GOOD face reads as selected (as `MoodFaces` exposes it).
  - `aMentionOffersPeopleAndInsertsTheHandle`: the text `"tea @mi"` with the cursor at the end and people Mira (`mira`) shows "Mira Calder  @mira". A click makes the text `"tea @mira "`, with the cursor after the space.
  - `theOpenButtonIsDisabledWhileSaving`: with `saving = true`, ↗, ➤, the faces and the field are disabled.
  - `theBoxResetsOnANewGeneration`: a host around `rememberComposerText`. A state going from `generation = 0, text = "a"` to `generation = 1, text = ""` empties the field; typing "b" calls `onText("b")`.
- [ ] **Step 2: Run** `./gradlew --max-workers=2 :features:journal:jvmTest --tests '*ComposerTest*'`. Expected: FAIL (no `Composer`).
- [ ] **Step 3: Implement:**
  - **Layout:** a `Surface(surfaceContainer)` with `MoodFaces(selected = state.face, onSelect = onFace, colored = true)`, then a row of `OutlinedTextField(state = textState, placeholder, lineLimits = MultiLine(maxHeightInLines = 4))`, an ↗ `IconButton` and a ➤ `IconButton`.
  - **Suggestions:** `PersonSuggestionRows` above the faces when `atWord(textState)` matches.
  - **Text sync:** `rememberComposerText` follows `SearchScreen`'s pattern (`rememberTextFieldState` and `snapshotFlow`), adding the reset on each new `generation`.
  - **Face taps:** if `tapFace` returns false, call `onFace(face)`, which opens the check-in as today.
  - **↗:** calls `onOpenEditor(handOff())`.
  - **Prompts:** the moved `UnknownHandlesSheet` shows while `pendingNewPeople` isn't empty.
  - **Errors:** an error shows under the field in `error` colour.
- [ ] **Step 4: Run** `./gradlew --max-workers=2 :features:journal:jvmTest :shared:compileCommonMainKotlinMetadata`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(journal): the composer replaces the face bar and Write (#129)`.

### Task 5: The lighter save moment, then docs and a device check

**Files:**
- Create: `features/journal/.../timeline/composer/ComposerMoment.kt`
- Modify: `timeline/TimelineScreen.kt` (the `moment` slot; rows use `Modifier.animateItem()` unless `reducedMotion()`), `timeline/EntryRow.kt` (`barGrows: Boolean = false`: the bar's height animates 0 → full once, never with reduced motion)
- Modify: `core/ui/.../components/SaveMoment.kt`: add `@Composable fun MomentOfferCard(onRemindMe: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier)`, the offer's text and two buttons from `SaveMoment`, so the copy stays in core/ui's resources (its `Res` is internal); `SaveMoment` uses it too
- Modify: `CLAUDE.md` (the journal module line: the composer and its moment; the `composer_draft` / `composer_saving` keys beside `editor_draft`)
- Test: `features/journal/src/jvmTest/.../timeline/composer/ComposerMomentTest.kt`, `EntryRowTest` (bar growth)

**Interfaces:**
- Consumes: Task 3 (`moment`, `newestSaved`, `momentShown`, `remindMe`, `notNow`); `momentLineText`, `MomentOfferCard`, `reducedMotion` from core/ui.
- Produces:
  - `const val COMPOSER_LINE_MS = 2_000L`
  - `@Composable internal fun ComposerMoment(moment: MomentUi, notifications: NotificationAccess?, onShown: () -> Unit, onRemindMe: () -> Unit, onNotNow: () -> Unit)`

- [ ] **Step 1: Write the failing tests** in `ComposerMomentTest` (`mainClock.autoAdvance = false` where timing matters):
  - `theLineShowsThenGoes`: with `MomentLine.ThisWeek(3, ENTRY)` and no offer, "3 entries this week" shows. After `COMPOSER_LINE_MS` it's gone and `onShown` ran once.
  - `theLineIsAnnounced`: its node has `SemanticsProperties.LiveRegion == LiveRegionMode.Polite`.
  - `noLineShowsNothingAndFinishes`: `line = null`, no offer: nothing visible, and `onShown` runs.
  - `theOfferStaysUntilAnswered`: with `offer = true`, the card ("Want a nudge around this time tomorrow?") is still there after 10 s. "Remind me" calls `onRemindMe` then `onShown`; "Not now" calls `onNotNow` then `onShown`.
  - `swipingTheOfferAwayIsNotNow`: `performTouchInput { swipeRight() }` on the card calls `onNotNow` and `onShown`.
  - `EntryRowTest.theBarGrowsInOnceWhenAsked`: with `barGrows = true` and the clock paused, the bar's height starts below full and reaches full. With `false` it's full on the first frame.
- [ ] **Step 2: Run** `./gradlew --max-workers=2 :features:journal:jvmTest --tests '*ComposerMomentTest*' --tests '*EntryRowTest*'`. Expected: FAIL (no `ComposerMoment` and no `barGrows`).
- [ ] **Step 3: Implement:**
  - **The line:** a small text above the composer, shown for `max(COMPOSER_LINE_MS, a11y recommended)`.
  - **The offer:** `MomentOfferCard` in a `SwipeToDismissBox` (either direction). `MomentOverlayTest` must still pass unchanged. "Remind me" also calls `(notifications ?: AlwaysGrantedNotifications).request { }`, as `MomentOverlay` does.
  - **The new row:** `TimelineContent` passes `barGrows = item.id == state.newestSaved` to that row.
  - Update the two CLAUDE.md lines.
- [ ] **Step 4: Run** the whole verification (CLAUDE.md "Verification"), one Gradle step per call: the test command, then `lint`, then `assembleDebug`, then the aapt2 permission check. Expected: all exit 0.
- [ ] **Step 5: Device check on the S10** (`R58M41QQW2E`), with the debug build and its sample journal. Each item is a pass or fail in the PR's Verification section:
  - a quick entry saves in place;
  - the row animates in and the line shows;
  - the keyboard keeps the composer, the suggestions and the new row visible;
  - ↗ carries the text and face;
  - a face tap with an empty box opens the check-in;
  - "remove animations" on shows no movement (restore the setting after).
- [ ] **Step 6: Commit** `feat(journal): the composer's lighter save moment (#129)`. Then file the follow-up issue from ruling 3: the editor and the composer share one prompt helper.
