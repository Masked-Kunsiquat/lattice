# Value tracker search conditions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a VALUE tracker's "at least" and "under" search conditions sum real values only, so Insights' value rows and search agree (#124).

**Architecture:** one change in the shared query builder (`SearchQuery.kt`), keyed on the tracker's stored kind. No new filter types, copy or UI.

**Tech Stack:** Kotlin Multiplatform, Room KMP (raw query, every value bound), kotlin.test on JVM.

**Spec:** `docs/superpowers/specs/2026-12-18-value-hand-off-design.md`

## Global Constraints

- Every value in the raw query is bound; none is spliced into the SQL. That includes the kind's stored form, which comes from `Converters().trackerKindToDb(TrackerKind.VALUE)`.
- Count and toggle trackers keep counting a bare tap as 1. `Had` and `DidNotHave` are unchanged.
- Never log search text or results.

## Review Focus

1. **A value-tracker day with real values and a bare tap:** "at least" compares the real values only (6 h plus a bare tap is not "at least 7").
2. **A value-tracker day with only bare taps:** it matches neither "at least" nor "under" (it has no amount).
3. **Count trackers:** two bare coffee taps still meet "at least 2". The existing `trackerConditionsArePerDay` covers this.
4. **Argument order:** the bound kind sits between the tracker id and the threshold. A misordered bind would compare kind with a number. The tests that use both a value and a count condition in one filter catch this.
5. **`count(filter)` and `search(filter)`:** both are built from the one builder, so "Show N entries" agrees.

---

### Task 1: Value trackers sum real values in search

**Files:**
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/search/SearchQuery.kt` (the `for (t in filter.trackers)` block)
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/search/SearchFilter.kt` (`TrackerTest` KDoc)
- Modify: `features/insights/src/commonMain/kotlin/com/lattice/features/insights/RowText.kt` (`searchFilter` KDoc)
- Modify: `CLAUDE.md` (Search: "a tap with no value counting 1")
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/search/SearchRepositoryTest.kt`

- [ ] **Step 1: Write the failing test** `aValueTrackerCountsOnlyRealValues` in `SearchRepositoryTest`, using the fixture's sleep (VALUE) and coffee (COUNT) trackers:
  - Day X: check-in taps `sleep 6.0` and a bare `sleep`. Day Y: one bare `sleep` tap. Day Z: `sleep 8.0`.
  - `AtLeast(7.0)` on sleep → `{Z}`.
  - `Below(7.0)` on sleep → `{X}`.
  - `AtLeast(1.0)` on sleep → `{X, Z}` (Y has no hours).
  - Combined with coffee: add two bare coffee taps on day X; `[sleep Below(7.0), coffee AtLeast(2.0)]` → `{X's entries}`.
  - `count(filter)` equals the number of `search(filter)` results for `AtLeast(7.0)`.
- [ ] **Step 2: Run** `./gradlew :core:data:jvmTest --tests "*SearchRepositoryTest*" --max-workers=2` in the foreground. Expected: FAIL (`AtLeast(7.0)` also returns X; `Below(7.0)` also returns Y).
- [ ] **Step 3: Implement.** In the tracker subquery, join `trackers tr ON tr.id = te.tracker_id`, and for `AtLeast` and `Below` use `HAVING sum(CASE WHEN tr.kind = ? THEN te.value ELSE coalesce(te.value, 1) END) >= ?` (or `< ?`). Bind the tracker id, then the VALUE kind's stored form, then the threshold. Update the comment above the block, the `TrackerTest` KDoc, the `searchFilter` KDoc, and CLAUDE.md's Search sentence.
- [ ] **Step 4: Run** `./gradlew :core:data:jvmTest --max-workers=2` in the foreground. Expected: PASS, with `trackerConditionsArePerDay` unchanged.
- [ ] **Step 5: Commit:** `fix(search): a value tracker's conditions count real values only (#124)`.
