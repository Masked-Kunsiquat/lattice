# Person page lists Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Each tab on the person page shows its newest 5 entries, then "See all N in search ›", which opens search filtered to the person.

**Architecture:**
- `PersonContent` takes the first 5 items of the tab's list and adds a see-all row when the tab has more.
- A tap calls a new `onSearch(SearchFilter)` callback. `peopleGraph` takes `onSearch` from `App`, which calls `navController.openSearch(filter, from = PersonDestination::class)`, as Insights does.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Navigation Compose, Compose resources.

**Spec:** `docs/superpowers/specs/2026-12-18-person-page-lists-design.md`

## Global Constraints

- **Branch:** `feature/person-page` (PR #138).
- **Copy:** "See all %1$d in search" is a `<plurals>` that keeps its number. The chevron is `LatticeIcons.ChevronRight`, decorative.
- **Filters:** `PersonFilter.How.WITH` from the With tab, `PersonFilter.How.MENTIONED` from the Mentioned tab.
- **Unchanged:** the tab counts, the stat tiles, the person data read.
- **Code style:** new code uses `Spacing`, never literal dp.

## Review Focus

1. **Exactly 5 entries:** no see-all row, 5 rows. Pinned by `exactlyFiveShowsNoSeeAll`.
2. **Switching tabs** shows the other tab's newest 5 and its own count. Pinned by `eachTabSeesAllWithItsOwnFilter`.
3. **A fast second tap** on see-all opens search once. `openSearch(from = PersonDestination::class)` guards this; it is not re-tested.
4. **Scrolling to the tabs** from a tile still lands on the tabs. `aTileScrollsToTheTabs` keeps passing; `tabsIndex` is unchanged, because the rows sit below the tabs.

---

### Task 1: Newest five and "See all" in search

**Files:**
- Modify:
  - `features/people/src/commonMain/kotlin/com/lattice/features/people/page/PersonContent.kt`: an `onSearch` parameter, `items.take(PREVIEW)` and the see-all row;
  - `features/people/src/commonMain/kotlin/com/lattice/features/people/PersonScreen.kt` and `PeopleNavigation.kt`: pass `onSearch` through;
  - `shared/src/commonMain/kotlin/com/lattice/shared/App.kt`: wire it to `openSearch`;
  - `features/people/src/commonMain/composeResources/values/strings.xml`;
  - `CLAUDE.md` (the people module line).
- Test: `PersonContentTest`, with `PersonTestFixtures.showPerson` gaining `searched: MutableList<SearchFilter>`.

**Interfaces:**
- Produces:
  - `PersonContent(…, onSearch: (SearchFilter) -> Unit = {})`;
  - `PersonScreen(…, onSearch: (SearchFilter) -> Unit)`;
  - `NavGraphBuilder.peopleGraph(onOpenEntry, onSearch: (SearchFilter) -> Unit, navController)`;
  - `internal const val PREVIEW = 5` in `PersonContent.kt`.
- Tags: `see-all-with`, `see-all-mentioned`.

- [ ] **Step 1: Failing tests** (`PersonContentTest`; the fixture's `state()` gains `mentionedIn: List<TimelineItem> = emptyList()`):
  - `aTabShowsItsNewestFive`: 8 with-entries (ids 1..8, newest first). Rows for ids 1–5 exist, id 6 doesn't, and `see-all-with` reads "See all 8 in search".
  - `eachTabSeesAllWithItsOwnFilter`:
    - With: tapping `see-all-with` records `SearchFilter(people = listOf(PersonFilter(1, WITH)))`.
    - Then Mentioned (7 entries): the tab reads "Mentioned (7)", and `see-all-mentioned` records `MENTIONED`.
  - `exactlyFiveShowsNoSeeAll`: 5 entries show 5 rows and no `see-all-with`.
  - Rows are found by their text (each entry's text is "Entry <id>").
- [ ] **Step 2: Run** `./gradlew :features:people:jvmTest --max-workers=2 --continue`. Expected: FAIL (`onSearch` is unknown).
- [ ] **Step 3: Implement** the parameter, `take(PREVIEW)`, and the row:
  - The row is a full-width clickable `Row` with `Text` plus a trailing `Icon(ChevronRight, null)`, padded `Spacing.screen` × `Spacing.item`, coloured `primary`.
  - Plural `person_see_all`: "See all %1$d in search".
  - Wire it through `PersonScreen`, `peopleGraph` and `App`.
  - Update the CLAUDE.md people line.
- [ ] **Step 4: Run** `./gradlew :features:people:jvmTest :features:people:compileCommonMainKotlinMetadata :shared:compileCommonMainKotlinMetadata --max-workers=2 --continue`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(people): the newest five, then See all in search (#129)`.
