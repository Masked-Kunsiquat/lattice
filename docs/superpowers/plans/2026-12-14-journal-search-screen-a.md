# Journal search, screen A: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (the owner runs these natively). Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the main search screen: a search box, filter chips, and highlighted results, opened from the Journal tab (#39, PR 2).

**Architecture:**
- `SearchViewModel` keeps one `SearchFilter`. It saves the filter as JSON in `SavedStateHandle` and loads results through `SearchRepository`, 50 at a time.
- The screen is a state-based text field (`TextFieldState`), a chip row and a `LazyColumn` of rows shared with the timeline.
- `@name` typed in the box offers people. Picking one turns it into a chip.

**Tech stack:** Compose Multiplatform 1.12.2, Material3 1.9.0, Koin, Room KMP, kotlinx-serialization.

**Spec:** `docs/superpowers/specs/2026-12-14-journal-search-design.md`, section "Screen A".

## Global constraints

- **Compose Multiplatform Material3 1.9.0 has `OutlinedTextField(state: TextFieldState, …)`.** Checked in its sources. Use it, not the value-based field. This is the version check #38 asked for; record it there.
- **Never log search text, results or people's names.**
- **Copy is exact:** "Search your journal" (nothing typed and no filters), "No entries match", "+ Filter", "More filters". Copy never says "causes" or "makes you".
- **Read the clock through `AppClock`:** date presets and "today" go through it.
- **ViewModels follow `journalModule`:** `viewModelOf`, and the journal ViewModels' tests (an in-memory DB, `TestViewModels`, `Dispatchers.Unconfined`).
- **More filters:** screen B comes in PR 3. Here the "More filters" chip is shown but disabled, and tracker conditions have no chip yet.
- **Build from the UI kit** (CLAUDE.md "## UI"):
  - the screen is a `SubPageScaffold`, with the search field as its `title` slot and the usual "Back";
  - the "Search your journal" and "No entries match" texts are `EmptyState`s;
  - spacing comes from `Spacing`.

  Chips, pickers and the shared row stay in `features/journal` until a second screen needs them; then they move to `core/ui`. The results list adds `imePadding()`, because the frame applies no insets.

## Review focus

1. **Process death.** A restored screen shows the same filter and results, and the box shows the restored text.
2. **An entry saved or deleted while search is in the back stack.** It shows up, or disappears, when search comes back to the front.
3. **Scrolling past 50.** The next page appends with no duplicates, and stops at the end.
4. **`@` with no matching person, or a person archived since.** The person picker offers only live people (archived ones last). Typed `@word` text that isn't picked stays a plain search word.
5. **Fast typing.** Only the last text runs a query (debounced 200 ms). A slower earlier query never overwrites a newer result (`mapLatest`).

---

### Task 1: data additions

**Files:**
- Modify: `core/data/.../search/SearchFilter.kt`: add `@Serializable` to `SearchFilter`, `PersonFilter`, `MoodRange`, `TrackerCondition`, `TrackerTest` (and each of its subtypes) and `DateRange`.
- Modify: `core/data/.../db/dao/SearchDao.kt`.
- Modify: `core/data/.../search/SearchRepository.kt`.
- Test: `core/data/src/commonTest/.../search/SearchFilterTest.kt` and `core/data/src/jvmTest/.../search/SearchRepositoryTest.kt`.

**Interfaces:**
- Produces:
  - `SearchFilter` round-trips through `Json.encodeToString` and back.
  - `suspend fun SearchRepository.usedTokens(kind: ContextKind): DataResult<List<String>>`: the distinct `entry_contexts.value` of that kind, most used first, ties by name.

- [ ] **Step 1: tests.**
  - `filterRoundTripsAsJson`: a filter with every field set, including `TrackerTest.AtLeast(6.0)`, comes back equal.
  - `usedTokensMostUsedFirst`: entries `~park` ×3, `~home` ×1 and `+work` ×2. `usedTokens(PLACE)` is `["park", "home"]`, and `usedTokens(CONTEXT)` is `["work"]`.
- [ ] **Step 2: run them.** Expected: they FAIL (no serializer, no `usedTokens`).
- [ ] **Step 3: implement.** The DAO query is `SELECT value FROM entry_contexts WHERE kind = :kind GROUP BY value ORDER BY count(*) DESC, value`.
- [ ] **Step 4: run.** `./gradlew --max-workers=1 --no-parallel :core:data:jvmTest --tests '*search*'`. Expected: PASS.
- [ ] **Step 5: commit.** `feat(data): serializable search filter, used tokens (#39)`.

### Task 2: a timeline row both screens share

**Files:**
- Create: `features/journal/.../timeline/EntryRow.kt`.
- Modify: `features/journal/.../timeline/TimelineScreen.kt` (the private `ItemRow` moves out).
- Test: `features/journal/src/jvmTest/.../timeline/EntryRowTest.kt`.

**Interfaces:**
- Produces: `@Composable internal fun EntryRow(item: TimelineItem, zone: TimeZone, photo: PhotoSlot, onClick: () -> Unit, showDate: Boolean = false, text: Highlighted? = null)`.
  - With `showDate`, the time line reads `formatDate(date) · time`.
  - With `text`, the body is `text.text`, with `text.ranges` drawn in `SpanStyle(fontWeight = Bold, background = primaryContainer)`.
  - Without `text`, the body is `item.text`, as today.

- [ ] **Step 1: tests (`runComposeUiTest`).**
  - `showsDateWhenAsked`: the date text is shown.
  - `highlightedTextIsShown`: the excerpt text is shown, and its annotated string has one span over the range.
  - The existing timeline tests still pass.
- [ ] **Step 2: run.** Expected: FAIL (no `EntryRow`).
- [ ] **Step 3: implement.** Move `ItemRow` and add the two parameters. `TimelineContent` calls `EntryRow(item, state.zone, photo, onClick)`.
- [ ] **Step 4: run.** `:features:journal:jvmTest`. Expected: PASS.
- [ ] **Step 5: commit.** `refactor(journal): share the timeline row (#39)`.

### Task 3: SearchViewModel

**Files:**
- Create: `features/journal/.../search/SearchViewModel.kt` and `SearchUiState.kt`.
- Modify: `features/journal/.../di/JournalModule.kt`.
- Test: `features/journal/src/jvmTest/.../search/SearchViewModelTest.kt`.

**Interfaces:**
- Consumes: `SearchRepository.search`, `count`, `usedTokens` and `highlight` (Task 1, PR 1); `PeopleRepository.people()`; `AppClock`.
- Produces: `class SearchViewModel(handle: SavedStateHandle, search: SearchRepository, people: PeopleRepository, clock: AppClock) : ViewModel`, with:
  - `val state: StateFlow<SearchUiState>`
  - `fun onText(text: String)`
  - `fun setFilter(filter: SearchFilter)`
  - `fun loadMore()`
  - `fun refresh()`
  - `fun suggestPeople(prefix: String): List<PersonSummary>`
  - `fun today(): LocalDate`
- `data class SearchUiState(val filter: SearchFilter, val phase: Phase, val results: List<SearchResult>, val endReached: Boolean, val people: List<PersonSummary>, val places: List<String>, val zone: TimeZone)`.
  - `enum Phase { IDLE, LOADING, DONE }`. `IDLE` means the filter is empty.
  - `data class SearchResult(val item: TimelineItem, val text: Highlighted)`.
- The saved-state key is `search_filter`, holding JSON.

- [ ] **Step 1: tests.** Use invented entries.
  - `emptyFilterIsIdle`: the phase is IDLE and there are no results.
  - `typingSearchesAfterTheDebounce`: `onText("walk")` finds "Walked the dog" within 1 s. The result's `text.ranges` mark "Walk".
  - `noMatchIsDoneAndEmpty`.
  - `pagesOfFifty`: with 120 matches, the first page is 50; `loadMore()` gives 100, then 120 and `endReached`. The ids are distinct.
  - `filterSurvivesProcessDeath`: a filter set on one ViewModel. A new ViewModel on the same `SavedStateHandle` starts with it, and its results.
  - `refreshSeesAnEntrySavedMeanwhile`.
  - `suggestPeopleMatchesHandleOrNameArchivedLast`: `suggestPeople("mi")` gives Mira, then an archived Mike. "Sam" is not in it.
  - `onlyTheLastTextCounts`: `onText("a")` then `onText("walk")` at once. The results are for "walk".
- [ ] **Step 2: run.** Expected: FAIL.
- [ ] **Step 3: implement.**
  - Text goes through its own `MutableStateFlow`, which is `debounce(200)`, then folded into the filter.
  - `setFilter` applies at once.
  - Results come from `filter.mapLatest { search.search(it, 50, 0) }`.
  - `loadMore` appends `search(filter, 50, results.size)`. It ignores a call while loading or after `endReached`.
  - `refresh` reloads `max(50, results.size)` rows from offset 0.
  - Every change of the filter writes `Json.encodeToString(filter)` to the handle.
- [ ] **Step 4: run.** `:features:journal:jvmTest --tests '*Search*'`. Expected: PASS.
- [ ] **Step 5: commit.** `feat(journal): search view model (#39)`.

### Task 4: the screen, the chips and the entry point

**Files:**
- Create: `features/journal/.../search/SearchScreen.kt`, `SearchChips.kt` and `FilterPickers.kt`.
- Modify: `JournalNavigation.kt` (adds `SearchDestination` and `NavGraphBuilder.searchScreen(onOpen, onBack)`), `TimelineScreen.kt` (adds an `onSearch` button) and `shared/.../App.kt` (wiring).
- Test: `features/journal/src/jvmTest/.../search/SearchContentTest.kt` and `NavOptionsTest.kt` if routes are listed there.

**Interfaces:**
- Consumes: Task 2's `EntryRow`; Task 3's ViewModel API.
- Produces:
  - `@Serializable object SearchDestination`.
  - `@Composable internal fun SearchContent(state, textState: TextFieldState, …callbacks)`, which is stateless so it can be tested.

**Layout and behaviour:**
- **Top bar:** `SubPageScaffold(title = { field }, onBack = …)`, where the field is `OutlinedTextField(state = textState)` with the placeholder "Search your journal", focused on open. A `snapshotFlow { textState.text }` calls `vm.onText`. On start, the field's text comes from the restored `state.filter.text`.
- **`@` suggestions:** while the word at the cursor starts with `@` and has at least one letter after it, a dropdown under the field lists `suggestPeople(word without @)`. A pick runs `textState.edit { replace(wordStart, wordEnd, "") }` and adds `PersonFilter(id, EITHER)`.
- **Chip row** (a horizontally scrolling `Row` of `InputChip`s, each with a × that removes its filter):
  - a person: `Mira`, `with Mira` or `mentioned Mira`;
  - a mood: a single face, or `😞–🙂` for a range;
  - a place: `~park`;
  - a context: `+work`;
  - a kind: `Entries` or `Check-ins`;
  - dates: the preset's name or `formatDate(from) – formatDate(to)`.

  After the chips come `AssistChip("+ Filter")`, a menu of Person, Mood, Place, Kind and Dates that each open a small dialog, and `AssistChip("More filters", enabled = false)`.
- **The pickers:**
  - **Person:** a list from `state.people`, live people first.
  - **Mood:** `MoodFaces`; one tap sets `MoodRange(face, face)`.
  - **Place:** `state.places`.
  - **Kind:** Entries or Check-ins.
  - **Dates:** "Last 7 days", "Last 30 days" and "This year", each inclusive of `vm.today()`.
- **Results:** `EntryRow(showDate = true, text = result.text)`. When the last visible index is within 10 of the end, `loadMore()` runs.
  - The IDLE state shows "Search your journal". DONE with no results shows "No entries match".
  - A `LifecycleResumeEffect` calls `refresh()`.
- **Entry point:** an `IconButton` with the text icon `🔍` at the end of the timeline's "How are you?" row, with the content description "Search". It calls `onSearch`. The timeline has no top bar, so this is the "Journal top bar" icon (my call, see below).

- [ ] **Step 1: tests (`runComposeUiTest` on `SearchContent`).**
  - `idleShowsThePrompt`.
  - `noMatchesShowsNoEntriesMatch`.
  - `aChipsXRemovesItsFilter`: the callback gets the filter without that person.
  - `atNameOffersPeopleAndPickingMakesAChip`: typing "lunch @mi" shows Mira; tapping her leaves "lunch " in the field and calls `setFilter` with the person (EITHER).
  - `plusFilterOpensTheMenu`: the menu lists Person, Mood, Place, Kind and Dates.
  - `moreFiltersIsDisabled`.
- [ ] **Step 2: run.** Expected: FAIL.
- [ ] **Step 3: implement.** Wire `searchScreen(onOpen = { navigate(EntryDestination(it)) }, onBack = popBackStack)` in `App.kt`, and `timelineScreen(onSearch = { navigate(SearchDestination) })`. Search is a sub-page, so the bottom bar hides.
- [ ] **Step 4: run** `:features:journal:jvmTest` and `:shared:compileCommonMainKotlinMetadata`. Expected: PASS.
- [ ] **Step 5: commit.** `feat(journal): search screen (#39)`.

### Task 5: docs, verification, device check, PR

- [ ] **CLAUDE.md:** the `features/journal` line gains `SearchDestination`, and the Search section gains a paragraph on screen A (saved-state key `search_filter`, `EntryRow` shared).
- [ ] **Full verification** from CLAUDE.md, then the permission check. Expected: all exit 0.
- [ ] **S10, debug build over its journal:**
  - search a word from the sample data;
  - add a person chip through `@`;
  - rotate;
  - send the app to the background and kill it (`am kill`), then reopen;
  - scroll past 50;
  - open a result and go back.

  Restore any setting changed.
- [ ] **Final review:** the whole branch, on opus. Fix Critical and Important findings with tests that fail first. Minors go to #56.
- [ ] **PR** "Journal search, part 2: search screen (#39)", body "Part of #39". Comment on #38 with the `TextFieldState` result.

## My calls

- **The search icon sits at the end of the "How are you?" row.** The timeline has no top bar, and adding one would cost the face row its place at the top.
- **Screen A's mood picker sets a single face.** Ranges and custom dates come with screen B. Screen A has date presets only.
- **"More filters" shows but is disabled until PR 3,** so the chip row doesn't change shape later.
- **The place picker lists the places actually used, most used first.** Contexts have no quick picker; the spec lists none for screen A.
