# People List Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild the People tab from core/ui pieces: a search field, a Today card when reminders are due, and rows with an initials face, name over handle, and a relative "last with".

**Architecture:**
- The match test moves out of `peopleMatching` into a shared core/ui function.
- `PeopleListViewModel` gains the search text (kept in its `SavedStateHandle`), today's date, and whether anyone exists at all.
- The screen splits into a stateless `PeopleListContent` that tests can drive. It reads the `TodayView` that `TodayViewModel` already provides for the badge.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (Material 3, compose resources), Koin `viewModelOf`, JVM Compose UI tests (`runComposeUiTest`).

**Spec:** `docs/superpowers/specs/2026-12-22-people-list-redesign-design.md`, with the mockup at `docs/superpowers/mockups/people-list-redesign.html`. Issue #167.

**Base:** build on `main` after #175 (Today) has merged. That PR changed `TodayViewModel.state` to `StateFlow<TodayView?>` (`TodayView(plan: TodayPlan, today: LocalDate)`), and the people list already reads `?.plan?.items` for its badge.

## Global Constraints

- **No data changes:** nothing changes in `core/data`, the schema or the backup. The unfiltered read is just a second `people.people(null)`.
- **Photos are out of scope:** #128 adds them; this PR only puts `InitialsFace` in the slot a photo will fill.
- **Build from core/ui:** `InitialsFace`, `SectionCard`, `FoldButton`, `EmptyState`, `Spacing`, `LatticeIcons.Search` and `LatticeIcons.Close`. No literal colours; new spacing comes from `Spacing`.
- **Screen text** lives in `features/people/src/commonMain/composeResources/values/strings.xml`. Every count is a `<plurals>`. No string resource starts with an emoji or symbol: 🎂, 📅 and ☎ are added in code.
- **Kept tags:** `people-today`, `filter-all`, `filter-$id`.
- **"Last with"** counts only "with" days, as `PersonSummary.lastWith` already does. A mention is never contact.
- **Every action the old screen offered stays reachable** (see the spec's inventory).

## Review Focus

1. **A date already past but still in the window** (`daysUntil < 0`) must read "on Dec 2" in the card's summary, never "in -2 days". The spec names only "today" and "in N days"; Today shows past dates as "On {date}". Test in Task 3.
2. **A restored search or label filter must never hide the controls that clear them.** "No people at all" comes from the unfiltered read, so a search matching no one still shows the field and "No one matches.". Tests in Tasks 2 and 3.
3. **Messy search text.** Surrounding spaces, a leading `@`, mixed case, and several words in either order all match; a bare "@" or spaces alone mean no search; a match must start at a word start ("am" doesn't find "Sam"). Test in Task 2.
4. **The fold keeps its own state.** Searching shows archived matches under a plain heading; clearing the search brings the fold back exactly as it was, open or closed. Test in Task 3.
5. **An archived match is still a way in.** A row under the "Archived (N)" heading opens that person's page. Test in Task 3.

---

### Task 1: The shared match test

**Files:**
- Modify: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/components/PersonSuggestions.kt`
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/components/PersonMatchesTest.kt` (create)

**Interfaces:**
- Produces: `fun personMatches(person: PersonSummary, prefix: String): Boolean`.
  - True when `prefix` (case ignored) starts the handle or any space-separated word of `displayName`. An empty prefix is false.
  - `peopleMatching` uses it, with unchanged behaviour: the cap and the archived-last order stay there.

- [ ] **Step 1: Write the failing test** `PersonMatchesTest`, using `PersonSummary(1, "Sam Lee", "slee", null)`:
  - `matchesAHandlePrefix`: "sl" and "SLEE" are true.
  - `matchesANameWordPrefix`: "sam", "le" and "LEE" are true.
  - `aMatchStartsAWord`: "am" and "ee" are false.
  - `emptyMatchesNothing`: "" is false.
- [ ] **Step 2: Run it and see it fail** (an unresolved reference): `./gradlew --max-workers=2 :core:ui:jvmTest --tests "*PersonMatchesTest*"`.
- [ ] **Step 3: Implement** `personMatches` by lifting the filter lambda out of `peopleMatching`, and make `peopleMatching` call it.
- [ ] **Step 4: Run** `:core:ui:jvmTest`. All must pass, including any existing `peopleMatching` tests.
- [ ] **Step 5: Commit** `refactor(ui): personMatches, the match test the suggestions and the people list share (#167)`.

### Task 2: The view model: search, today, anyone

**Files:**
- Modify: `features/people/src/commonMain/kotlin/com/lattice/features/people/PeopleListViewModel.kt`
- Test: `features/people/src/jvmTest/kotlin/com/lattice/features/people/PeopleListViewModelTest.kt` (its `setUp` builds the view model with a `SavedStateHandle` and the clock)

**Interfaces:**
- Consumes: `personMatches` (Task 1).
- Produces:
  - `PeopleListViewModel(people: PeopleRepository, relationships: RelationshipRepository, savedState: SavedStateHandle, clock: AppClock)`. Koin's existing `viewModelOf(::PeopleListViewModel)` supplies all four; check that the Koin verify test still passes.
  - `val search: StateFlow<String>`: `savedState.getStateFlow("people_search", "")`. It is a separate flow so the field updates at once.
  - `fun setSearch(text: String)`: writes `people_search`.
  - `fun refreshDay()`: reads `clock.today()` again.
  - `internal fun searchWords(text: String): List<String>`: trims, splits on whitespace, strips leading `@`s from each word, and drops empty words.
  - `PeopleListUiState` gains:
    - `today: LocalDate`;
    - `searching: Boolean` (`searchWords(search)` isn't empty);
    - `anyone: Boolean` (the unfiltered `people.people(null)` isn't empty).
- **Filtering:** while searching, `active` and `archived` both hold only the people for whom every search word passes `personMatches`. The label filter still applies first, and a filter on a deleted label still falls back to All.

- [ ] **Step 1: Write the failing tests.** Use invented people: "Sam Lee" (`sam`), "Lee Ann" (`leeann`), "Alex Park" (`apark`).
  - `searchNarrowsByNameWordAndHandle`:
    - "lee" gives Sam Lee and Lee Ann;
    - "@apa" gives Alex Park;
    - "sam lee", "lee sam" and "  Sam  " each give Sam Lee only;
    - "am" gives no one, while `anyone` stays true.
  - `blankOrBareAtIsNoSearch`: "   " and "@" give `searching == false`, with all three active.
  - `searchCombinesWithTheLabelFilter`: a label on Sam Lee only, with that filter and "lee", gives Sam Lee only.
  - `searchShowsArchivedMatches`: Lee Ann archived, with "lee", gives `active == [Sam Lee]` and `archived == [Lee Ann]`.
  - `aRestoredSearchNeverHidesEveryone` (Review Focus 2): with search "zzz", `active` and `archived` are empty, and `anyone` is true.
  - `searchSurvivesRecreation`: a view model on handle `h` calls `setSearch("ale")`. A new view model on the same `h` has `search.value == "ale"`, and its state shows only Alex Park.
  - `searchWordsCleansTheText` (Review Focus 3): `searchWords(" @Sam  lee ") == listOf("Sam", "lee")`, and `searchWords("@") == emptyList()`.
  - `todayIsTheClocksDay`: `state.today == LocalDate(2026, 12, 4)`.
- [ ] **Step 2: Run them and see them fail:** `./gradlew --max-workers=2 :features:people:jvmTest --tests "*PeopleListViewModelTest*"`.
- [ ] **Step 3: Implement** the constructor, `search`, `setSearch`, `refreshDay`, `searchWords`, and the combined state. Keep `create` and `editError` as they are.
- [ ] **Step 4: Run** `:features:people:jvmTest`. All must pass, including the Koin verify test.
- [ ] **Step 5: Commit** `feat(people): the people list can search, and knows today and whether anyone exists (#167)`.

### Task 3: The screen

**Files:**
- Modify: `features/people/src/commonMain/kotlin/com/lattice/features/people/PeopleListScreen.kt`
- Modify: `features/people/src/commonMain/composeResources/values/strings.xml`. Remove `people_last_with` and `people_no_check_ins` once they're unused.
- Create: `features/people/src/jvmTest/kotlin/com/lattice/features/people/PeopleListContentTest.kt`
- Keep passing: `LabelFiltersTest`, `TodayActionTest`, `LastWithTest`.

**Interfaces:**
- Consumes: Task 2's state, `search`, `setSearch` and `refreshDay`; `TodayView` (from #175); core/ui's `formatShortDate(date, today)` (from #175); `formatLastWith(date, today)` (`LastWith.kt`).
- Produces:
  - `PeopleListContent(state: PeopleListUiState, search: String, today: TodayView?, onSearch: (String) -> Unit, onLabelFilter: (Long?) -> Unit, onOpenPerson: (Long) -> Unit, onOpenToday: () -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier)`, internal. It holds the top bar, the field, the chips, the card, the rows, the fold, the FAB and the empty states.
  - `PeopleListScreen` keeps its signature. It collects the state, calls `viewModel.refreshDay()` and `todayViewModel.refreshDay()` on resume, and keeps the add dialog.

**Strings** (new):

| name | text |
|---|---|
| `people_search_placeholder` | `Search people` |
| `people_clear_search` | `Clear search` |
| `people_no_match` | `No one matches.` |
| `people_today_card` (plurals) | one `Today · %1$d reminder`, other `Today · %1$d reminders` |
| `people_today_card_description` (plurals) | one `Today, %1$d reminder: %2$s`, other `Today, %1$d reminders: %2$s` |
| `people_today_date` | `%1$s · %2$s, %3$s` (label as stored and trimmed, name, when) |
| `people_today_when_today` | `today` |
| `people_today_in_days` (plurals) | one `in %1$d day`, other `in %1$d days` |
| `people_today_on` | `on %1$s` (`formatShortDate(on, today.today)`, Review Focus 1) |
| `people_today_touch` | `Stay in touch · %1$s` |
| `people_row_description` | `%1$s, @%2$s, last with %3$s` |

**Layout**, in a `LazyColumn` with `Spacing.screen` side padding and room at the bottom for the FAB, as today:
1. **The top bar:** `TodayAction(count, onOpenToday)`, kept. The count is `today?.plan?.items?.size ?: 0`.
2. **When `state.anyone`:**
   - An `OutlinedTextField(value = search, onValueChange = onSearch)`, tag `people-search`, single line, placeholder `people_search_placeholder`. The leading icon is `LatticeIcons.Search` (decorative). While `search` isn't empty, the trailing `IconButton` is `LatticeIcons.Close` with description `people_clear_search`, tag `people-search-clear`, and calls `onSearch("")`.
   - The label chips as today (when labels exist).
3. **The Today card,** when `today` has items and `!state.searching`. It is a `SectionCard(title = null, onClick = onOpenToday)`, tag `people-today-card`, holding:
   - `people_today_card`;
   - a muted `bodyMedium` summary line with `maxLines = 1` and an ellipsis. The summary is the items in plan order, joined with " · ". A date item is "🎂 " (birthday, `DateMath.isBirthday`) or "📅 ", then `people_today_date`. A touch item is "☎ " then `people_today_touch`.
   - Semantics: one button whose content description is `people_today_card_description` with the summary.
4. **Empty states,** checked in this order, only once `state.loaded`:
   - `!state.anyone` → `people_none`;
   - `state.searching` with no active or archived match → `people_no_match`;
   - a label filter with no active or archived person → `people_none_with_label`.
5. **The rows** (`state.active`), tag `person-row-{id}`. Each is a `Row` with `InitialsFace(displayName, seed = id, size = 40.dp)`, then a weighted `Column` holding the name (`titleMedium`) over "@handle" (muted), then `formatLastWith(lastWith, state.today)` (muted) at the end. There are no dividers; `Spacing.item` separates the rows. The whole row is one click target, and its semantics are replaced by one button with content description `people_row_description` (`clearAndSetSemantics` with `role = Role.Button` and an `onClick` action, so TalkBack can still activate it).
6. **The archived people:**
   - **Searching,** with archived matches: a plain `Text` `people_archived_count` (tag `people-archived-heading`), then those rows always shown. The fold's `rememberSaveable` state isn't touched.
   - **Not searching,** with archived people: `FoldButton` `people_archived_count` (tag `people-archived-fold`), and the rows only while it is open, as today. The rows may be drawn slightly muted.
7. **The FAB** "Add person" calls `onAdd`. The screen opens `PersonEditDialog` exactly as today.

- [ ] **Step 1: Write the failing tests** in `PeopleListContentTest`. Use invented data and a fixed `today = LocalDate(2026, 12, 4)` in both the state and a `TodayView`.
  - `aRowReadsAsOneButtonAndOpensThePerson`:
    - `PersonSummary(3, "Sam Lee", "sam", LocalDate(2026, 12, 1))` shows "Sam Lee", "@sam" and "3 days ago". Check the exact words against `LastWithTest`.
    - `person-row-3`'s content description is "Sam Lee, @sam, last with 3 days ago".
    - A click records `3`.
  - `theTodayCardSummarisesDueItems`:
    - A plan of `DateItem(1, 7, "Sam", "Birthday", Dec 7, daysUntil = 3, turns = null, emptyList())` and `TouchItem(8, "Alex", 2, null, Dec 4, null)` shows "Today · 2 reminders" and "🎂 Birthday · Sam, in 3 days · ☎ Stay in touch · Alex".
    - A click on `people-today-card` records an open of Today.
  - `aPastDateReadsOnItsDate` (Review Focus 1): `DateItem(2, 9, "Ana", "Diwali", LocalDate(2026, 12, 2), daysUntil = -2, …)` gives a summary of "📅 Diwali · Ana, on Dec 2".
  - `theCardHidesWhileSearchingOrWithNothingDue`: `search = "sa"` with `searching = true` shows no `people-today-card`; an empty plan shows no card either. `people-today` stays in both cases.
  - `searchingShowsArchivedMatchesAndTheFoldComesBack` (Review Focus 4 and 5):
    - Not searching, with one archived person (id 5): the fold is closed and `person-row-5` is absent.
    - Recomposed with `searching = true` and the archived match: `people-archived-heading` reads "Archived (1)", and clicking `person-row-5` records `5`.
    - Recomposed with the search cleared: the fold is closed again and `person-row-5` is absent.
  - `noOneMatches`: `searching = true` with nothing shows "No one matches.". It does the same with a label filter set.
  - `noPeopleHidesSearchAndChips`: `anyone = false`, `loaded = true` and one label show the `people_none` text, with no `people-search` and no `filter-all`.
  - `clearSearchEmptiesTheField`: with `search = "sam"`, a click on `people-search-clear` records `onSearch("")`.
- [ ] **Step 2: Run them and see them fail:** `./gradlew --max-workers=2 :features:people:jvmTest --tests "*PeopleListContentTest*"`.
- [ ] **Step 3: Implement** the strings, `PeopleListContent` and the slimmed `PeopleListScreen`.
- [ ] **Step 4: Run** `:features:people:jvmTest`. All must pass, including `LabelFiltersTest`, `TodayActionTest` and `LastWithTest` unedited.
- [ ] **Step 5: Commit** `feat(people): the people list with search, a Today card and face rows (#167)`.

### Task 4: Docs and module checks

**Files:**
- Modify: `CLAUDE.md`.
  - The features/people entry: the list's search (`people_search`), the Today card, the face rows.
  - The core/ui components entry: `personMatches`.

- [ ] **Step 1: Update CLAUDE.md** as above.
- [ ] **Step 2: Run** each separately:
  - `./gradlew --max-workers=2 :core:ui:jvmTest :features:people:jvmTest :features:journal:jvmTest`. The journal suite is included because the composer and the check-in use `peopleMatching`.
  - `./gradlew --max-workers=2 :core:ui:compileCommonMainKotlinMetadata :features:people:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata`.

  All must pass.
- [ ] **Step 3: Commit** `docs: CLAUDE.md for the people list redesign (#167)`.
