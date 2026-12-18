# Insights PR 3: the person-page line, implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (the owner chose native execution plus one opus final review). Steps use checkbox (`- [ ]`) syntax.

**Goal:** On a person's page, one "Days with them" mood line (#58, part 3 of 3); this closes #58.

**Architecture:**
- `InsightsRepository.personLine(personId, today)` reads all days from the first "with" day and runs part 1's `personLine()`.
- `PersonViewModel` exposes it as a `StateFlow<PersonLine>`, read again on each resume.
- `PersonContent` formats it above the With/Mentioned tabs.
- `signedTenths` moves to core/ui, since a second module now needs it.

**Tech Stack:** Kotlin Multiplatform, Room KMP, Koin, Compose Multiplatform resources.

**Spec:** `docs/superpowers/specs/2026-12-16-insights-v1-design.md` ("Person page", Population "A person", Anti-goals).

**Branch:** `feature/insights-person-line`, off `main` (written stacked on `feature/insights-tab`; rebased once #122 merged).
- Ruling: the plan first said "off main", but `signedTenths` and its callers, including `WeekdayStrip`, exist only on #122's branch, and both PRs touch `InsightsRepository.kt`.
- Cost if wrong: one retarget when #122 merges, which GitHub does itself.

## Global Constraints
- **Copy** (spec, verbatim):
  - Holds: "Days with them tend to go with better mood: about +0.5 of a face (likely +0.1 to +0.9) · 22 days" (or "worse mood").
  - Unclear: "No clear difference in mood on days with them · 22 days".
  - Thin: "Not enough days yet (9 of 14)".
  - Never "causes" or "makes you".
- **Scope:** mood only, all time, no span and no switch. The line shows only for someone marked "with" at least once (`PersonLine.None` → nothing).
- **A mention is never contact:** only `entry_contacts` counts.
- No ranking of people anywhere.
- Repositories return `DataResult` and rethrow `CancellationException`. Clock only through `AppClock`.
- Strings live in people's `composeResources/values/strings.xml`. Day counts use `<plurals>` that keep their number. Minus is U+2212, through `signedTenths`.

## Review Focus
1. **Someone only @mentioned, never "with":** no line. The test is in Task 2.
2. **A new check-in "with" them, then back to the page:** the line updates on resume. Test in Task 3.
3. **A failed read:** no line, and the page is otherwise unchanged; never an error banner for an aside. Ruling; test in Task 3.
4. **Days before anyone was ever "with"** don't count as "without": part 1's `personLine` already filters from `firstContactDay`. Task 2 pins it through the repository.
5. **A person deleted while their page is open:** the existing back-out still works. The line flow must not crash on a missing id (`personLine` on unknown contacts gives None).

---

### Task 1: `signedTenths` moves to core/ui
**Files:**
- Create `core/ui/src/commonMain/kotlin/com/lattice/core/ui/text/Tenths.kt`: public `fun signedTenths(x: Double): String`, the body moved unchanged from insights' `RowText.kt`.
- Move its test cases from `RowTextTest` into `core/ui/src/jvmTest/.../text/TenthsTest.kt`.
- Delete it from `RowText.kt`, and import the core/ui one in `RowText.kt`, `RowCard.kt` and `WeekdayStrip.kt`.

- [ ] Write `TenthsTest`, with RowTextTest's existing signedTenths assertions copied over. Run `./gradlew :core:ui:jvmTest --tests "*TenthsTest*"`. Expected: FAIL, unresolved reference.
- [ ] Move the function. Run `./gradlew :core:ui:jvmTest :features:insights:jvmTest`. Expected: PASS.
- [ ] Commit: `refactor(ui): signedTenths in core/ui (#58)`.

### Task 2: `InsightsRepository.personLine`
**Files:**
- Modify `core/data/.../insights/InsightsRepository.kt`: `suspend fun personLine(personId: Long, today: LocalDate): DataResult<PersonLine>`.
  - `dao.firstContactDay()` null → `PersonLine.None`.
  - Otherwise read the same `InsightsData` as `load(firstContactDay, today)`, in one read transaction (share a private reader with `load`), and return `personLine(data, personId)`.
- Test: `core/data/src/jvmTest/.../insights/InsightsRepositoryTest.kt`.

**Interfaces:** Produces `InsightsRepository.personLine(personId: Long, today: LocalDate): DataResult<PersonLine>`.

- [ ] Write the tests:
  - `aPersonNeverWithHasNoLine`: Sam is only `@sam` in an entry → `PersonLine.None`.
  - `aPersonWithFewDaysIsThin`: 3 check-ins with Sam and 20 without, from the first "with" day → `PersonLine.Thin(3)`.
  - `daysBeforeAnyWithDoNotCount`: 30 mood days before the first "with", then 14 with Sam and 14 without → `Unclear(14)` or `Holds(14, …)`. Assert `withDays == 14`, and that thin isn't triggered by the 30 earlier days.
- [ ] Run `./gradlew :core:data:jvmTest --tests "*InsightsRepositoryTest*"`. Expected: FAIL (unresolved).
- [ ] Implement. Run again. Expected: PASS.
- [ ] Commit: `feat(insights): the person line's read (#58)`.

### Task 3: `PersonViewModel.moodLine`
**Files:**
- Modify `features/people/.../PersonViewModel.kt`:
  - constructor `+ insights: InsightsRepository`, placed after `reminders`;
  - `val moodLine: StateFlow<PersonLine>`, from `combine(personId.filterNotNull(), reads)` mapped latest to `insights.personLine(id, clock.today())`;
  - a non-Success result → `PersonLine.None` (Ruling: an aside never shows an error);
  - `stateIn(WhileSubscribed(5_000), PersonLine.None)`;
  - `refreshDay()` also bumps `reads`, a `MutableStateFlow<Int>`, so each resume reads again.
- Update `PersonViewModelTest`'s constructor call and `PeopleKoinModuleTest`. `viewModelOf` resolves the new argument, since `InsightsRepository` is a data-module single.

- [ ] Write the tests in `PersonViewModelTest`:
  - `theMoodLineFollowsAResume`: None at first; add 14 "with" check-ins plus 14 without; `refreshDay()` → not None.
  - `aFailedReadShowsNoLine`: run `DROP TABLE tracker_events` (a closed Room DB hangs) → `PersonLine.None`, while `state.page` still loads.
- [ ] Run `./gradlew :features:people:jvmTest --tests "*PersonViewModelTest*"`. Expected: FAIL.
- [ ] Implement. Run `./gradlew :features:people:jvmTest`. Expected: PASS.
- [ ] Commit: `feat(people): the person page reads its mood line (#58)`.

### Task 4: The line on the page
**Files:**
- Modify `features/people/.../page/PersonContent.kt`:
  - new parameter `moodLine: PersonLine = PersonLine.None`;
  - `item(key = "mood-line")` just before `"tabs"`, shown unless the line is None;
  - `bodyMedium`, `onSurfaceVariant`, padding `Spacing.screen`.
- `PersonScreen.kt` passes `viewModel.moodLine`.
- Strings in `features/people/src/commonMain/composeResources/values/strings.xml`:
  - `person_mood_better`: "Days with them tend to go with better mood: about %1$s of a face (likely %2$s to %3$s) · %4$s";
  - `person_mood_worse`: the same with "worse mood";
  - `person_mood_unclear`: "No clear difference in mood on days with them · %1$s";
  - `person_mood_thin`: "Not enough days yet (%1$d of %2$d)" (second argument `MIN_DAYS`);
  - plurals `person_mood_days`: "%1$d day" / "%1$d days".
- Better or worse comes from the sign of `estimate`.
- Update CLAUDE.md: the people module line ("the 'Days with them' mood line") and the Insights section (the person line through `InsightsRepository.personLine`).

- [ ] Write the tests in `PersonContentTest`:
  - `aHoldingLineReadsInFull`: `Holds(22, 0.5, 0.1, 0.9)` → the spec's exact holds sentence;
  - `aWorseLineSaysWorse`: `Holds(22, -0.5, -0.9, -0.1)` → "…worse mood: about −0.5 of a face (likely −0.9 to −0.1) · 22 days";
  - `unclearAndThinRead`: `Unclear(22)` and `Thin(9)` → the spec's sentences;
  - `noLineForNone`: no node contains "Days with them" or "Not enough days";
  - `theLineNeverSaysCauses`: for each state, the text has no "causes" or "makes you".
- [ ] Run `./gradlew :features:people:jvmTest --tests "*PersonContentTest*"`. Expected: FAIL.
- [ ] Implement. Run `./gradlew :features:people:jvmTest`. Expected: PASS.
- [ ] Run the full CLAUDE.md verification (tests, lint, assembleDebug, aapt2). Check on the S10, which holds 1,400 days, that a sample person's page shows the line.
- [ ] Commit: `feat(people): the "Days with them" line (#58)`.
