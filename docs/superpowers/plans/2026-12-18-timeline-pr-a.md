# Timeline PR (a) Implementation Plan: the flipped list, rows and week strip

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The timeline reads like a journal you scroll back through:
- the list runs oldest at the top to today at the bottom, under a week strip;
- rows have a mood bar, rendered tokens and chips;
- search shows the same rows.

**Architecture:**
- **Data:** core/data gains two pure functions. A token renderer turns raw text plus a handle→name map into display text with token ranges and an offset map. A rendered variant of `highlight` maps search matches onto that display text.
- **Row:** `EntryRow` (shared with search) draws the new row.
- **Screen:** `TimelineScreen` becomes a `reverseLayout` `LazyColumn` under a pinned header: the month title, 🔍, and a week strip in a `HorizontalPager`.
- **What stays until PR (b):** the five faces (pinned at the bottom as a stand-in for the composer's face row) and the Write button. PR (b) replaces both with the composer.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform (foundation pager, LazyColumn), Room KMP, kotlinx-datetime.

**Spec:** `docs/superpowers/specs/2026-12-17-timeline-redesign-design.md` (goals 1–4 and the row and search parts of goal 3; goals 5 and 6 are PR (b)).

## Global Constraints

- **Rules:**
  - AppClock only ("today" for the headings and the strip).
  - The text is the source of truth: rendering is display only and never rewrites stored text.
  - No literal colours: mood colours come from `LocalMoodColors`, token colours from `MaterialTheme`.
  - Screen text goes in compose resources; counts are `<plurals>`. Use `Spacing`, not literal dp, in new code.
  - Icons come from `LatticeIcons`.
- **The strip never marks a missed day:** an empty day is blank, never a gap or a failure.
- **`EntryRow` keeps one implementation,** shared with search.
- **Performance:** on the S10's 1,400-day sample journal, the list opens at today with no visible jump. If it can't, stop and ask: paging would come in here.
- **Unchanged:** the "Check in" launcher shortcut and the digest's Today action.
- **Size:** under ~100 changed files.

## Rulings made in this plan (for the owner to check)

1. **Logging in PR (a):** the "How are you?" faces move to a pinned bar at the bottom, and the Write button stays. Both are replaced by the composer in PR (b), so the app is never left without its quick ways to log.
2. **Flipped list:** `LazyColumn(reverseLayout = true)` with the data kept newest first. Each day is emitted as its rows (newest first) and then its heading, so on screen the heading sits above that day's oldest row, and the list opens at today with no scroll jump.
3. **Tracker tokens** (`#coffee(2)`) render as "coffee 2", the `#` dropped and the value after a space.
4. **Token colours:**
   - people: `primary`;
   - places: `secondary`;
   - contexts: `tertiary`;
   - trackers: `onSurfaceVariant`.

   Plain colour, no background, so search's highlight background still reads on top of them.
5. **Unresolved `@handle`:** shown as the handle without its `@`, in the people colour. The handle→name map covers every handle in `person_handles` (primary or not) and archived people too.
6. **Row chips:** a new `core/ui` `TagChip` (a small, non-clickable pill: the row itself is the click). It is used for tracker chips (`emoji tag value`) and "with" people (the name). The check-in redesign will reuse it.
7. **Month title:** the month and year of the topmost visible row's date ("December"; the year only outside the current year).
8. **The strip:**
   - It highlights today only (the spec leaves the scrolled-day highlight to the builder; skipped).
   - A tap scrolls to that day's heading, or the nearest earlier day with entries; if there's none, it does nothing.
   - It has a page per week back to the week of the first entry, and never pages past today.

## Review Focus

1. **Opening a 1,400-day journal:** the first frame shows today's rows above the face bar, with no jump. Measure on the S10.
2. **Offsets around emoji and accents:** surrogate pairs, combining marks, and a token at the very start or end of the text. A rendered offset must never split a surrogate pair, and a mapped highlight must never land outside its rendered token.
3. **A search match touching a token:** a match on "noor" inside `@noor` highlights the whole "Noor Haddad", and an excerpt that would start inside a token starts at that token instead.
4. **A day with entries but no mood** shows a dot in the strip, and a day with none shows nothing. A day's face is the mean valence through `Face.nearest`, the same as the Insights calendar.
5. **Time zone:** rows group by the stored `localDate`, not by the viewing zone, the same as today's headings.

---

### Task 1: Handle names and the token renderer (core/data)

**Files:**
- Modify: `core/data/.../db/JournalDao.kt` (the DAO that holds `timeline()`)
- Modify: `core/data/.../repository/JournalRepository.kt`
- Create: `core/data/.../tokens/RenderedText.kt`
- Test: `core/data/src/commonTest/.../tokens/RenderedTextTest.kt`
- Test: the existing JournalRepository test file, for `handleNames`

**Interfaces:**
- Produces:
  - `fun JournalRepository.handleNames(): Flow<Map<String, String>>`: each handle in `person_handles` mapped to its person's `display_name`, archived people included.
  - `data class RenderedToken(val range: IntRange, val kind: TokenKind)`
  - `data class RenderedText(val text: String, val tokens: List<RenderedToken>, val rawToShown: IntArray)`: `rawToShown[i]` is the rendered offset of raw char `i`, with size `raw.length + 1`. It overrides `equals` and `hashCode` over all three fields.
  - `fun renderTokens(raw: String, names: Map<String, String>): RenderedText`

- [ ] **Step 1: Write the failing tests**
  - `aPersonShowsTheirName`: `renderTokens("Lunch with @noor", mapOf("noor" to "Noor Haddad")).text == "Lunch with Noor Haddad"`, and the token range covers exactly "Noor Haddad" with kind PERSON.
  - `anUnknownHandleShowsItself`: "@sam" with an empty map renders "sam".
  - `contextsAndPlacesDropTheirSymbol`: "Team lunch ~office +work" renders "Team lunch office work", with PLACE and CONTEXT ranges.
  - `aTrackerShowsItsValue`: "#coffee(2) done" renders "coffee 2 done"; "#walk" renders "walk".
  - `offsetsMapEveryRawChar`: for "☕ @noor x", `rawToShown` is monotonic, raw index of `@` maps to the token's first char, and the last entry equals the rendered length.
  - `plainTextIsUnchanged`: no tokens gives the same text, no tokens, and the identity map.
  - `handleNamesCoverEveryHandle` (repository test): a person with handles `noor` (primary) and `nh`, archived, gives both keys mapped to the name.
- [ ] **Step 2: Run them and watch them fail.** Run `./gradlew :core:data:jvmTest --tests '*RenderedTextTest*' --max-workers=2`. Expected: compile failure (no `renderTokens`).
- [ ] **Step 3: Implement `renderTokens`** on `TokenParser.scan` (spans in order). Copy the plain text between spans; render each span per Rulings 3 and 5; record the mapping. Every raw char inside a token maps to the token's rendered start, except the name chars, which map linearly where lengths match. Add the DAO query `SELECT h.handle, p.display_name FROM person_handles h JOIN people p ON p.id = h.person_id` and `handleNames()`.
- [ ] **Step 4: Run the tests and watch them pass.**
- [ ] **Step 5: Commit** `feat(data): render tokens for display, with names for handles (#129)`.

### Task 2: Highlight on rendered text (core/data search)

**Files:**
- Modify: `core/data/.../search/Highlight.kt`
- Test: the existing `HighlightTest` (or its equivalent in core/data commonTest)

**Interfaces:**
- Consumes: `renderTokens` and `RenderedText` (Task 1).
- Produces:
  - `data class Highlighted(val text: String, val ranges: List<IntRange>, val tokens: List<RenderedToken> = emptyList())`: the new field has a default, so the existing callers compile.
  - `fun highlightRendered(raw: String, query: String, names: Map<String, String>, window: Int = 160): Highlighted`

- [ ] **Step 1: Write the failing tests**
  - `aMatchInsideATokenMarksTheWholeToken`: `highlightRendered("Lunch with @noor", "noor", mapOf("noor" to "Noor Haddad"))` gives text "Lunch with Noor Haddad", ranges `[11..21]` and one PERSON token.
  - `plainMatchesMapAcrossTokens`: "walked ~park then +work" with "then" marks "then" at its rendered offsets.
  - `anExcerptNeverStartsInsideAToken`: a 300-char text with `@noor` at the cut point starts its excerpt at the rendered token (after "…").
  - `existingHighlightIsUnchanged`: the existing `highlight` tests still pass. `highlight` keeps its behaviour, refactored to share `matchRanges(raw, query)`.
- [ ] **Step 2: Run them and watch them fail.**
- [ ] **Step 3: Implement.**
  - Extract `matchRanges(text, query): List<IntRange>` from `highlight`.
  - `highlightRendered` renders the full text, maps each raw range through `rawToShown`, widens a range that touches a token to the whole token, and merges.
  - It then cuts the window in rendered space with `highlight`'s rules, moving a start that falls inside a token back to that token's start (or forward if the token is longer than the window). It never splits a surrogate pair.
  - Tokens are clipped to the excerpt like ranges.
- [ ] **Step 4: Run the tests and watch them pass.**
- [ ] **Step 5: Commit** `feat(data): search excerpts on rendered tokens (#129)`.

### Task 3: TagChip and token colours (core/ui)

**Files:**
- Create: `core/ui/.../components/TagChip.kt`
- Create: `core/ui/.../theme/TokenColors.kt`
- Test: `core/ui/src/jvmTest/.../components/TagChipTest.kt`

**Interfaces:**
- Produces:
  - `@Composable fun TagChip(text: String, modifier: Modifier = Modifier)`: a pill with `labelMedium` text on `surfaceVariant` and padding from `Spacing.tight`. It has no click and no role; its semantics are just its text.
  - `@Composable fun tokenColor(kind: TokenKind): Color`, per Ruling 4.

- [ ] **Step 1: Write the failing test** `aTagChipIsTextOnly`: it shows "☕ coffee 2", has no `OnClick` action and no `Role`.
- [ ] **Step 2: Run it and watch it fail;** then **Step 3: implement;** then **Step 4: watch it pass;** then **Step 5: commit** `feat(ui): TagChip and token colours (#129)`.

### Task 4: The new row, in the timeline and search (journal)

**Files:**
- Modify: `features/journal/.../timeline/EntryRow.kt`
- Modify: `features/journal/.../search/SearchViewModel.kt` (and `SearchUiState.kt`)
- Modify: `features/journal/.../search/SearchScreen.kt`
- Test: `features/journal/src/jvmTest/.../timeline/EntryRowTest.kt` (new)
- Test: the existing search screen and view model tests

**Interfaces:**
- Consumes: `renderTokens`, `highlightRendered`, `handleNames()`, `TagChip`, `tokenColor`.
- Produces:
  - `EntryRow(item, zone, photo, onClick, names: Map<String, String>, showDate = false, text: Highlighted? = null)`: `names` is new and required.
  - Search's result rows carry `Highlighted` from `highlightRendered`, with `names` from `handleNames()`.

- [ ] **Step 1: Write the failing tests** (`EntryRowTest`):
  - `aCheckInShowsChipsAndNoKindWord`: a check-in with tracker `☕ coffee 2` and with-person "Jo" shows chips "☕ coffee 2" and "Jo", and no "Check-in" text.
  - `tokensShowAsNames`: text "Lunch with @noor ~office" shows "Lunch with Noor Haddad office".
  - `aMoodedRowHasItsBar`: a node tagged `mood-bar` exists for a row with a mood, and none for a row without one.
  - `searchRowsRenderTokens` (search screen test): a result for "noor" shows "Noor Haddad", not "@noor".
- [ ] **Step 2: Run them and watch them fail.**
- [ ] **Step 3: Implement the row:**
  - a `Row`: a 4 dp bar in `LocalMoodColors.of(Face.nearest(valence))`, tagged `mood-bar`, with the content column to its right;
  - the time muted at the start;
  - the text as an `AnnotatedString` with token colours and the search marks;
  - `TagChip`s in a `FlowRow`;
  - `TimelinePhotos` as today.

  Remove the "Check-in" label and the divider (spacing separates rows). The timeline passes `maxLines = 4` as today.
- [ ] **Step 4: Run the tests and watch them pass,** along with the existing search tests.
- [ ] **Step 5: Commit** `feat(journal): the new entry row, shared with search (#129)`.

### Task 5: The flipped timeline and the week strip (journal)

**Files:**
- Modify: `features/journal/.../timeline/TimelineViewModel.kt`
- Modify: `features/journal/.../timeline/TimelineScreen.kt`
- Create: `features/journal/.../timeline/WeekStrip.kt`
- Modify: `features/journal/src/commonMain/composeResources/values/strings.xml`
- Test: the existing timeline screen and view model tests, rewritten
- Test: `WeekStripTest.kt` (new)

**Interfaces:**
- Consumes: Task 4's `EntryRow`, `handleNames()`, `MoodFaces`.
- Produces:
  - `TimelineUiState(days, loaded, zone, names: Map<String, String>, marks: Map<LocalDate, DayMark>, firstDay: LocalDate?)`
  - `sealed interface DayMark { data class Mood(val face: Face) : DayMark; data object Plain : DayMark }`
  - `internal fun dayHeading(date: LocalDate, today: LocalDate): String`: "Today", "Yesterday", "Tue 15 Dec", or "Mon 15 Dec 2025" outside the current year. Today and Yesterday come from resources.
  - `internal fun weekOf(page: Int, today: LocalDate): List<LocalDate>`: page 0 is the 7 days ending today, page n is 7·n days earlier.
  - `internal fun listIndexOf(date: LocalDate, days: List<DaySection>): Int?`: the heading index of that day, or the nearest earlier day's.

- [ ] **Step 1: Write the failing tests:**
  - `headingsReadTodayYesterdayThenDates` (four cases, including another year);
  - `weekPagesEndToday`;
  - `marksAreTheDaysMeanFaceOrADot`: two entries valence 1.0 and 0.0 give `Mood(Face.nearest(0.5))`; a day with entries and no mood gives `Plain`; a day with no entries gives no key;
  - `aTapScrollsToThatDayOrTheNearestEarlier`;
  - screen: `itOpensAtToday`: with 3 days, the newest row is the last visible above the face bar, with no scroll needed;
  - screen: `theTitleFollowsTheScroll`;
  - screen: `swipingTheStripNeverPassesToday`;
  - screen: `aStripDayTapScrollsTheList`;
  - screen: `theFaceBarStillStartsACheckIn`.
- [ ] **Step 2: Run them and watch them fail.**
- [ ] **Step 3: Implement:**
  - The view model combines `timeline()` and `handleNames()`; `marks` come from `groupByDay`.
  - The screen is a `Column`:
    - a header with the month title, 🔍 and `WeekStrip`;
    - the `LazyColumn(reverseLayout = true)` per Ruling 2, with headings small, uppercase and muted;
    - a pinned `MoodFaces` bar.

    The FAB stays.
  - `WeekStrip` is a `HorizontalPager(reverseLayout = true)` with `pageCount` from `firstDay`. Each day shows its weekday letter, its mark and its date, with today highlighted.
- [ ] **Step 4: Run the tests and watch them pass;** then run `:features:journal:jvmTest` in full.
- [ ] **Step 5: Device check (S10, the 1,400-day journal):**
  - it opens at today with no jump (measure the first frame);
  - scroll back a year: the title follows;
  - the strip swipes and a tap jumps;
  - search rows render tokens.
- [ ] **Step 6: Commit** `feat(journal): the flipped timeline and the week strip (#129)`, and update CLAUDE.md's journal and core/ui lines.
