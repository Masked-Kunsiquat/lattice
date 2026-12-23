# Entry read view redesign Implementation Plan (#164)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild the entry read view from core/ui pieces: a day-part title, a header card with face, mood word and energy (closes #145), the text rendered as the timeline renders it, tapped trackers as pills, a People card with contact modes, and suggestions without raw tokens.

**Architecture:** Rework `EntryContent` and `EntryViewModel` in place (their draft, Find details and "Save to…" machinery stays). core/data gains one observed read, `JournalRepository.contactModes(entryId)`. The timeline's private token styling moves to core/ui so the row and the read view share it.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Room KMP, kotlinx-datetime, Compose UI tests (`runComposeUiTest`) on JVM.

**Spec:** `docs/superpowers/specs/2026-12-22-entry-view-and-editor-redesign-design.md`, the "Read view" sections, its read-view inventory, anti-goal and constraints. The editor sections are #165: out of scope here.

## Global Constraints

- The read view never shows a raw token: everything it shows goes through core/data `tokens/renderTokens(text, names)` (no `@ # ~ +`, no `(value)`; `_` as a space for trackers, places, contexts; an unknown handle shows as `renderTokens` shows it). `renderTokens` itself does not change.
- A mention is never contact: "mentioned" never implies "with".
- No schema or backup change. core/data gains only the contact-mode read.
- Screen text in `features/journal/src/commonMain/composeResources/values/strings.xml`; dates and times formatted in code; no literal colours or dp (use `Spacing`, `MaterialTheme`, `LocalMoodColors`).
- Faces only through core/ui (`Face.emoji()`, `Face.label()`, `LocalMoodColors`), people's faces only through `InitialsFace` (so #132 and #128 stay one-place swaps).
- Read now/today only through `AppClock`.
- Kept exactly: the tags `edit`, `find-details`, `sentence-$i`, `person-with-$id`, `person-mentioned-$id`, `save-to-text`; Find details rules; the bottom bar, sheet, `sheetClosesAfterSave` and saves in flight; the photo grid; snackbars; leaving when the entry is gone only once resumed; suggestions stopping on pause.
- House rules for the builder: Gradle in the foreground, one invocation per call, `./gradlew --stop` after each; `--max-workers=2`; never bypass commit signing; no push, no `gh`, no devices. Commit after each task with the message given.

## Review Focus

1. **A handle with no matching person** (renamed handle, deleted person): shows as `renderTokens` shows it (handle text without `@`), never `@sam`. Test in Task 4.
2. **A person both "with" and mentioned:** listed once, as "with", tagged `person-with-$id` only. Test in Task 4.
3. **A "with" person with no mode** (older check-ins, imported Daylio entries have none): reads "with" alone, never crashes on a missing map key. Tests in Tasks 1 and 4.
4. **Energy without a mood can't show a face:** an entry with `mood = null` shows "No mood set" and no energy word. Test in Task 4.
5. **A suggestion that echoes a token** ("likes #coffee at ~the_market"): the card shows "likes coffee at the market", and saving stores that rendered text. Test in Task 3.

---

### Task 1: Contact-mode read (core/data)

**Files:**
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/db/dao/JournalDao.kt`
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/repository/JournalRepository.kt` (next to `handleNames()`)
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/repository/JournalRepositoryTest.kt`

**Interfaces:**
- Produces: `fun JournalRepository.contactModes(entryId: Long): Flow<Map<Long, ContactMode?>>`: person id → the mode written with that contact (null when none was given). Only people in `entry_contacts` are keys. A plain `Flow` (observed read), like `handleNames()`.

- [ ] **Step 1: Write the failing tests** in `JournalRepositoryTest`:
  - `contactModesReadsEachContactsMode`: save a check-in (`saveCheckIn(CheckInDraft(..., with = listOf(WithPerson(sam, ContactMode.CALL), WithPerson(zoe, null)), ...))`); `assertEquals(mapOf(sam to ContactMode.CALL, zoe to null), repo.contactModes(id).first())`.
  - `contactModesIsEmptyForAnEntryWithNoContacts`: a long entry whose text mentions `@sam`; `assertEquals(emptyMap(), repo.contactModes(id).first())` (a mention is never contact).
- [ ] **Step 2: Run** `./gradlew :core:data:jvmTest --tests "*JournalRepositoryTest*"`; expect a compile failure (no `contactModes`).
- [ ] **Step 3: Implement.** DAO: `@Query("SELECT person_id, mode FROM entry_contacts WHERE entry_id = :entryId") fun contactModes(entryId: Long): Flow<List<ContactModeRow>>` with a small row class `ContactModeRow(@ColumnInfo(name = "person_id") val personId: Long, val mode: ContactMode?)` beside `HandleNameRow`. Repository maps to `associate { it.personId to it.mode }`.
- [ ] **Step 4: Run** the same command; expect PASS.
- [ ] **Step 5: Commit** `feat(data): read an entry's contact modes (#164)`.

### Task 2: Shared token styling in core/ui

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/text/TokenText.kt`
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/timeline/EntryRow.kt` (delete the private `styled`, call the shared one)
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/text/TokenTextTest.kt`

**Interfaces:**
- Produces: `@Composable fun tokenText(text: String, tokens: List<RenderedToken>, marks: List<IntRange> = emptyList()): AnnotatedString`: each token coloured `tokenColor(kind)`; each mark styled as `EntryRow.styled` styles it today (`onPrimaryContainer`, bold, `primaryContainer` background, over a token's colour). Also `@Composable fun tokenText(rendered: RenderedText): AnnotatedString = tokenText(rendered.text, rendered.tokens)`.

- [ ] **Step 1: Write the failing test** `tokenTextColoursTokensAndMarks` (in `runComposeUiTest { setContent { LatticeTheme { result = tokenText(...) } } }`): for `renderTokens("Coffee with @sam", mapOf("sam" to "Sam Lee"))`, the span over "Sam Lee" has `tokenColor(TokenKind.PERSON)`; with `marks = listOf(0..5)` the span over "Coffee" has `fontWeight == FontWeight.Bold`.
- [ ] **Step 2: Run** `./gradlew :core:ui:jvmTest --tests "*TokenTextTest*"`; expect a compile failure.
- [ ] **Step 3: Implement** `TokenText.kt` by moving `styled`'s body; `EntryRow` calls `tokenText(...)` in both places.
- [ ] **Step 4: Run** `./gradlew :core:ui:jvmTest --tests "*TokenTextTest*" :features:journal:jvmTest --tests "*timeline*" --tests "*search*"`; expect PASS (the row and search tests are unchanged).
- [ ] **Step 5: Commit** `refactor(ui): share the timeline's token styling (#164)`.

### Task 3: Read view state (`EntryViewModel`)

**Files:**
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/entry/read/EntryViewModel.kt`
- Test: `features/journal/src/jvmTest/kotlin/com/lattice/features/journal/entry/read/EntryViewModelTest.kt`, `.../SuggestionsTest.kt`

**Interfaces:**
- Consumes: `JournalRepository.contactModes(entryId)` (Task 1), `JournalRepository.handleNames()`.
- Produces, on `EntryUiState`:
  - `names: Map<String, String> = emptyMap()`: lowercase handle → name, from `handleNames()`.
  - `contactModes: Map<Long, ContactMode?> = emptyMap()`: from `contactModes(id)`.
  - `today: LocalDate = LocalDate(1970, 1, 1)`: `clock.today()`, set in `open`.
  - `sentences` stays raw (indices still match Find details).

- [ ] **Step 1: Write the failing tests:**
  - `EntryViewModelTest.loadsNamesAndContactModes`: a check-in with Sam "with" as `ContactMode.IN_PERSON`; after `open`, `state.names["sam"] == "Sam"`, `state.contactModes == mapOf(samId to ContactMode.IN_PERSON)`, `state.today == LocalDate(2026, 12, 4)` (the test's `FixedAppClock`).
  - `SuggestionsTest.suggestionsAreShownRendered`: the fake suggester returns, for a sentence "Sam likes #coffee at ~the_market.", the suggestion text "likes #coffee at ~the_market" (grounding must still accept it: build it from the sentence's own words); the Ready card's row text is `"likes coffee at the market"`; `saveSuggestion(..., text = row.text, ...)` stores `"likes coffee at the market"` (read back via `PersonMemoryRepository`).
- [ ] **Step 2: Run** `./gradlew :features:journal:jvmTest --tests "*entry.read*"`; expect failures (unknown fields; raw text in the card).
- [ ] **Step 3: Implement.** In `open`: add `today = clock.today()` to the first update; extend the existing `combine` with `journal.handleNames()` and `journal.contactModes(id)` (five flows: use the `combine(vararg)`/nested form) and copy both into the state. In `findDetails`, after `ground(...)`, read `journal.handleNames().first()` once per run and map each kept suggestion to `it.copy(text = renderTokens(it.text, names).text)`; then drop any whose rendered text, trimmed and lowercased, equals an already-kept one or is in `memory.existingTexts(person.id)` (already trimmed and lowercased; reuse the set the run read for `ground`). Grounding and the prompt do not change.
- [ ] **Step 4: Run** the same command; expect PASS, including every existing test.
- [ ] **Step 5: Commit** `feat(journal): read view state gains names, contact modes and rendered suggestions (#164)`.

### Task 4: The read view screen (`EntryContent`)

**Files:**
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/entry/read/EntryScreen.kt`
- Modify: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/entry/Formatting.kt` (add `formatEntryDate`)
- Modify: `features/journal/src/commonMain/composeResources/values/strings.xml`
- Test: `features/journal/src/jvmTest/kotlin/com/lattice/features/journal/entry/read/EntryContentTest.kt`

**Interfaces:**
- Consumes: `EntryUiState.names/contactModes/today` (Task 3), `tokenText` (Task 2), core/ui `loggedWhen(at: LocalDateTime, today: LocalDate)`, `SectionCard`, `TagChip`, `InitialsFace(name, seed, modifier, size)`, `Face.label()`, `LocalMoodColors.current.of(face)`, core/data `EnergyStep.nearest`.
- Produces: `internal fun formatEntryDate(date: LocalDate, today: LocalDate): String`: `formatDate` without the year when `date.year == today.year` ("Fri 4 Dec"), with it otherwise ("Fri 4 Dec 2025").

**New strings** (exact):
- `entry_energy_low` "Low energy", `entry_energy_ok` "OK energy", `entry_energy_high` "High energy"
- `entry_no_mood` "No mood set"
- `entry_person_with` "with", `entry_person_with_in_person` "with · in person", `entry_person_with_call` "with · call", `entry_person_with_messages` "with · messages", `entry_person_mentioned` "mentioned"
- `entry_people` "People"
(`entry_kind_check_in` "Check-in" and `entry_title` "Entry" are reused as the kind word.)

**Layout, top to bottom** (spec Goals 1–8): top bar title `loggedWhen(local, state.today)` (actions unchanged); header `SectionCard(title = null)`; the sentences; tapped-tracker pills; People card; `SuggestionCard`; `PhotoGrid`. Column spacing `Spacing.item`, screen padding `Spacing.screen`.

- **Header card:** with a mood: the face emoji (`titleLarge` or larger, smaller than the save moment's) in a circle with a 2 dp border in `LocalMoodColors.current.of(face)`; beside it line 1 `"${face.label()} · ${energyWord}"` (just the mood word when energy is null; `titleMedium`) and line 2, muted (`onSurfaceVariant`, `bodyMedium`), `"$kind · ${formatEntryDate(local.date, today)}, ${formatTime(h, m)}"`. Without a mood: line 2 then a muted `entry_no_mood`. The card is one TalkBack item (`Modifier.semantics(mergeDescendants = true)`), tag `entry-header`.
- **Sentences:** each `Text(tokenText(renderTokens(sentence, state.names)))`, `bodyLarge`, with today's selection modifiers and tags. The bottom bar's "Save to…" opens the sheet with the **rendered** sentence text (`saving = renderTokens(state.sentences[index], state.names).text`).
- **Pills:** `FlowRow` of `TagChip` for `entry.trackers.filter { it.source == EventSource.TAP }`, worded as `EntryRow` words them (emoji, tag with `_` as space, then `formatValue(value)`); no row when none. The `AssistChip`s go.
- **People card:** shown only when `withPeople` or `mentioned` is non-empty. Rows: `withPeople` in order, then `mentioned` not already among them. Each row: `InitialsFace(name, seed = id, size = 40.dp)`, the name (`bodyLarge`, weight 1), the note (muted `bodyMedium`): mode IN_PERSON/CALL/MESSAGES → the matching `entry_person_with_*`, null mode or no key → `entry_person_with`; mentioned → `entry_person_mentioned`. The row is one button (`Modifier.clickable(role = Role.Button)` + merged semantics) calling `onOpenPerson(id)`, tagged `person-with-$id` or `person-mentioned-$id`.

- [ ] **Step 1: Update the existing tests and write the new ones** in `EntryContentTest` (extend the fixture: `names = mapOf("zoe" to "Zoe")`, `today = LocalDate(2026, 12, 22)`):
  - `readViewShowsSentencesAndPeople`: now asserts `onNodeWithText("Lunch with Zoe.")` exists and `onNodeWithText("@zoe", substring = true).assertDoesNotExist()`; the header shows `"Entry · Fri 4 Dec, 09:05"`; the person tags and the tap still work.
  - `noRawTokenIsShown`: text `"Had #coffee(2) at ~the_market with @ghost."` with `names = emptyMap()` → `onNodeWithText("Had coffee 2 at the market with ghost.")` exists; no node contains `#`, `~`, `@` or `(2)` (check each with `substring = true`).
  - `headerShowsMoodWordAndEnergy`: `mood = Mood(0.8, 1.0)` → text `"Good · High energy"` exists (use `Face.nearest(0.8).label()`'s English via the theme; assert the literal).
  - `noMoodShowsNoMoodSet`: `mood = null` → "No mood set" exists, "energy" (substring) does not.
  - `titleIsTheDayPart`: the top bar shows `loggedWhen(LocalDateTime(2026,12,4,9,5), LocalDate(2026,12,22))`'s value (compute it in the test).
  - `onlyTappedTrackersBecomePills`: trackers `[TrackerUse(1,"sleep","😴",7.5,EventSource.TAP), TrackerUse(2,"coffee","☕",null,EventSource.TEXT)]` → "😴 sleep 7.5" exists, "☕ coffee" does not.
  - `peopleCardShowsModesAndListsSomeoneOnce`: withPeople Sam (mode CALL) and Alex (no mode), mentioned Sam and Zoe → texts "with · call", "with", "mentioned" exist; `person-mentioned-7` (Sam) does not exist; tapping `person-with-9` records 9.
  - `saveToStartsFromTheRenderedSentence`: long-press `sentence-0`, Save to… → `save-to-text` holds "Lunch with Zoe.".
  - Keep the other existing tests passing unchanged.
- [ ] **Step 2: Run** `./gradlew :features:journal:jvmTest --tests "*EntryContentTest*"`; expect the new and updated tests to fail.
- [ ] **Step 3: Implement** the layout above, the strings and `formatEntryDate`; delete the old `PeopleRow` and the `rememberTokenColors`/`highlightTokens` use in this file (they stay for the editor).
- [ ] **Step 4: Run** `./gradlew :features:journal:jvmTest`; expect PASS (the whole module: suggestions, editor and timeline tests included).
- [ ] **Step 5: Commit** `feat(journal): redesigned entry read view, energy shown (#164, closes #145)`.

### Task 5: Module checks

- [ ] **Step 1: Run** `./gradlew :features:journal:compileCommonMainKotlinMetadata :core:ui:compileCommonMainKotlinMetadata :core:data:compileCommonMainKotlinMetadata`; expect BUILD SUCCESSFUL (no JVM-only API in common code).
- [ ] **Step 2: Run** `./gradlew :core:ui:jvmTest`; expect PASS (`LatticeIconsTest` and the rest unaffected).
- [ ] **Step 3:** Update `CLAUDE.md`'s `features/journal` line for `EntryDestination` ("read view: a day-part title, a header card with mood and energy, the text rendered like the timeline, tapped-tracker pills, a People card with contact modes (`JournalRepository.contactModes`), …") and core/ui's list (`text/TokenText`: the shared token styling). Commit `docs: CLAUDE.md for the new read view (#164)`.
