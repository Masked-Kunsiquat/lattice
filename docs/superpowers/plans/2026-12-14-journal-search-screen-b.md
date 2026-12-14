# Journal search, screen B ("More filters") Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** "More filters" (#39, PR 3): every filter at once, with a live "Show N entries" button that returns to screen A.

**Architecture:**
- Screen B edits a draft copy of A's `SearchFilter`. B is its own destination and has its own view model.
- A's whole filter (text included, so the count is right) travels in the route as JSON.
- "Show N entries" writes the draft back into A's back-stack `savedStateHandle` and pops, the same pattern as `SUGGEST_KEY`. A applies the result through `setFilter`, which keeps A's own box text.
- Edits are pure functions on `SearchFilter`, so they are tested without UI.

**Tech Stack:**
- Compose Multiplatform (Material3 1.9.0, with `DateRangePicker`)
- Koin
- `SearchRepository.count` / `usedTokens`, `TrackerRepository.all()`

**Spec:** `docs/superpowers/specs/2026-12-14-journal-search-design.md` ("Screen B").

## Global Constraints

- Build from the `core/ui` kit (CLAUDE.md "## UI"):
  - `SubPageScaffold("More filters", onBack)`, with the button in its `bottomBar` slot;
  - `Spacing`;
  - `EmptyState` where a section has nothing to offer;
  - no literal colours.
- **Copy:**
  - the button reads "Show N entries" ("Show 1 entry");
  - with a count of 0 it reads "No entries match" and is disabled;
  - with an empty draft it reads "Done".
  - Copy never says "causes" or "makes you".
- **Clock:** "today" comes from `AppClock`.
- **Privacy:** never log the filter, the text or the counts.
- **PR size:** under ~100 files. The PR is stacked on #67 (base `feat/search-screen-a`).

## My calls

- **Back discards the draft;** only the button applies it. "Clear" in the bar empties the draft, except the text.
- **People:**
  - every person is offered as a chip, archived people last;
  - a picked person shows a With / Mentioned / Either toggle (Either by default).
- **Mood:** two face rows, "From" and "To", plus "Any mood". Picking one end alone makes a range of that face.
- **Trackers:** "+ Add tracker" opens a dialog to pick a tracker (archived ones last), then a test that fits its kind:
  - toggle: "Had it" or "Didn't have it";
  - count or value: "At least" or "Under", plus a number.
- **Places and contexts:** chips from `usedTokens`, most used first.
- **Kind:** Any, Entries or Check-ins.
- **Dates:** Any, the three presets, or "Custom…" (a `DateRangePicker` dialog).
- **The count** runs on every draft change (`mapLatest`, no debounce: B has no typing).
- **On screen A:**
  - "More filters" becomes enabled;
  - tracker conditions show as chips: "😴 Sleep at least 6", "😴 Sleep under 6", "☕ Coffee", "No ☕ Coffee";
  - a mood range shows as "😞–🙂".

## Review Focus

- **A tracker that is archived or deleted** while B is open, or named in a restored filter: a chip and a condition with no tracker must not crash. Label it "A tracker".
- **The custom date range picked backwards, or with only one end:** it must still give `from <= to`, or no range.
- **Process death on B:** the draft is restored from saved state, not reset from the route argument.
- **A's text typed but not yet debounced** when More filters opens: B's count must use what the box shows.
- **The number field:** empty, `.` or `,` input must never throw. A comma decimal is accepted.

---

### Task 1: Filter edits and tracker chips on A

**Files:**
- Create: `features/journal/.../search/FilterEdits.kt`
- Modify: `SearchChips.kt` (`chipsFor` takes trackers), `SearchUiState.kt` (`trackers: List<TrackerEntity>`), `SearchViewModel.kt` (adds `TrackerRepository`), `JournalKoinModuleTest`
- Test: `FilterEditsTest.kt`, `SearchChipsTest.kt`

**Interfaces (produces):**
- `SearchFilter.togglePerson(id: Long)`
- `SearchFilter.withHow(id: Long, how: PersonFilter.How)`
- `SearchFilter.withMoodEnd(from: Face?, to: Face?)`, which yields `MoodRange?`
- `SearchFilter.plusTracker(c: TrackerCondition)`, which replaces any condition on the same tracker
- `SearchFilter.minusTracker(id: Long)`
- `SearchFilter.togglePlace(p)`, `toggleContext(c)`
- `SearchFilter.clearedKeepingText()`
- `parseAmount(s: String): Double?`, which accepts `,` and returns null when the input isn't a number
- `trackerChipLabel(c: TrackerCondition, t: TrackerEntity?): String`
- `chipsFor(filter, people, trackers, today)`

- [ ] Test first:
  - each edit;
  - `parseAmount("6,5") == 6.5`, and `parseAmount("") == null`, `parseAmount(".") == null`;
  - `trackerChipLabel` for each test, and for a missing tracker ("A tracker");
  - `chipsFor` puts the tracker chips after the mood chip.
- [ ] Watch the tests fail, implement them, watch them pass (`:features:journal:jvmTest`), commit.

### Task 2: MoreFiltersViewModel

**Files:**
- Create: `search/MoreFiltersViewModel.kt` and `search/MoreFiltersUiState.kt`
- Modify: `JournalKoinModule.kt`
- Test: `MoreFiltersViewModelTest.kt`

**Interfaces:**
- `MoreFiltersViewModel(handle, search, people, trackers, clock)`.
  - It reads the route argument `filter` (JSON) once.
  - It keeps the draft under `more_filters_draft`, and a restored draft wins over the route argument.
- `state: StateFlow<MoreFiltersUiState(draft, count: Int?, people, trackers, places, contexts, today)>`
- `edit(f: (SearchFilter) -> SearchFilter)`
- `clear()`

- [ ] Tests:
  - `countFollowsTheDraft` (two entries, a kind filter makes the count 1);
  - `draftSurvivesProcessDeath` (the restored draft beats the route argument);
  - `clearKeepsText`;
  - `emptyDraftHasNoCount` (count null).
- [ ] RED, GREEN, commit.

### Task 3: Screen B, navigation and the hand-back

**Files:**
- Create: `search/MoreFiltersScreen.kt` (`MoreFiltersScreen` and `internal MoreFiltersContent`) and `search/TrackerConditionDialog.kt`
- Modify: `JournalNavigation.kt` (`MoreFiltersDestination(filter: String)`, `MORE_FILTERS_RESULT = "more_filters_result"`, `moreFiltersScreen(onShow, onBack)`, `searchScreen` observing the result), `SearchScreen.kt` (`onMoreFilters`, chip enabled), `SearchChips.kt`, `App.kt`
- Test: `MoreFiltersContentTest.kt`, and `SearchContentTest` (the More filters chip calls `onMoreFilters`)

- [ ] Tests:
  - the button's copy for counts null, 0, 1 and 12, and for an empty draft;
  - tapping a person adds it, and the toggle sets How;
  - a place chip toggles;
  - "Clear" empties everything but the text;
  - in the tracker dialog, a toggle tracker offers "Had it" / "Didn't have it", a count tracker offers a number, and an empty number disables Add.
- [ ] The hand-back: `SearchViewModel.applyMoreFilters(f)` is `setFilter(f)`, which keeps the box text. Test `moreFiltersKeepTheBoxText`.
- [ ] RED, GREEN, commit.

### Task 4: Docs, verification, PR

- [ ] Update the CLAUDE.md Search section and module line.
- [ ] Run the full verification, then lint and assembleDebug, then the permissions check.
- [ ] On the S10, tour: More filters → person and tracker conditions → Show N → the chips on A → back.
- [ ] Opus whole-branch review, one fix pass, then minors go to an issue.
- [ ] Open the PR "Journal search, part 3: More filters (#39)", based on `feat/search-screen-a`.
