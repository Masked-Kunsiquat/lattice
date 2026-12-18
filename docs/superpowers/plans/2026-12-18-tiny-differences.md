# Tiny differences Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a difference that rounds to zero at one decimal is shown with enough decimals to be nonzero (#126).

**Architecture:** one core/ui formatter for an estimate and its range. Insights' RowCard and WeekdayStrip and the person page's MoodLine call it.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, kotlin.test, Compose desktop UI tests.

**Spec:** `docs/superpowers/specs/2026-12-18-tiny-differences-design.md`

## Global Constraints

- The statistics are untouched: this is display only.
- Copy never says "causes". U+2212 minus for negatives.

## Review Focus

1. **Ordinary rows:** "+0.6 (likely +0.3 to +0.9)" is unchanged (one decimal).
2. **Exactly 0** in a range (an unclear row's end) does not by itself force more decimals.
3. **Negative tiny figures:** −0.04 reads "−0.04", never "−0.0".
4. **The weekday cell and its spoken description agree** on precision.
5. **Two decimals is the cap** (the owner's ruling). A range end near zero never adds decimals to an ordinary row.

---

### Task 1: signedFigures and its three callers

**Files:**
- Modify: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/text/Tenths.kt`
- Modify: `features/insights/src/commonMain/kotlin/com/lattice/features/insights/RowCard.kt`, `WeekdayStrip.kt`
- Modify: `features/people/src/commonMain/kotlin/com/lattice/features/people/page/PersonContent.kt` (`MoodLine`)
- Modify: `CLAUDE.md` (Insights: `signedFigures` and `plainTenths` live in core/ui)
- Test: `core/ui/src/jvmTest/.../text/TenthsTest.kt`, `features/insights/src/jvmTest/.../InsightsContentTest.kt`, `features/people/src/jvmTest/.../page/PersonContentTest.kt`

**Interfaces:**
- Produces: `fun signedFigures(estimate: Double, vararg others: Double): List<String>`. The estimate and its range share one precision, which only the estimate decides: two decimals when one decimal would show a nonzero estimate as zero, otherwise one. Two is the cap. Each figure keeps its own sign (U+2212 minus); exactly 0 is "0.0". It replaces `signedTenths`.

> Revised after the final review: the owner ruled "only the estimate decides, two decimals max" on #126. The first version let any figure add decimals, up to three.

- [ ] **Step 1: Write the failing tests**
  - `TenthsTest.signedFiguresGrowOnlyWhenOneDecimalHidesTheEstimate`:
    - `(0.6, 0.3, 0.9)` → `["+0.6", "+0.3", "+0.9"]`
    - `(0.04, 0.01, 0.07)` → `["+0.04", "+0.01", "+0.07"]`
    - `(-0.04, -0.07, -0.01)` → `["−0.04", "−0.07", "−0.01"]`
    - a range end near zero keeps one decimal: `(0.3, 0.02, 0.58)` → `["+0.3", "+0.0", "+0.6"]`
    - `(0.2, 0.0, 0.4)` → `["+0.2", "0.0", "+0.4"]`
    - `(0.0, -0.1, 0.1)` → `["0.0", "−0.1", "+0.1"]`
    - two decimals, the cap: `(0.004, 0.001, 0.007)` → `["+0.00", "+0.00", "+0.01"]`
  - `TenthsTest.signedFiguresKeepTheSign`: the old `signedTenths` sign cases, one value each (`+0.6`, `−0.3`, `+0.3` for 0.25, `0.0`, `+1.0`, `+12.5`).
  - `InsightsContentTest.aRangeEndNearZeroKeepsOneDecimal`: a better row with `0.3, 0.02, 0.58` reads "about +0.3 of a face (likely +0.0 to +0.6)".
  - `InsightsContentTest.aTinyDifferenceShowsTwoDecimals`: a better row with `0.04, 0.01, 0.07` reads "about +0.04 of a face (likely +0.01 to +0.07)". A tiny holding Monday's cell is "+0.04", and its description says "Monday: about +0.04 of a face (likely +0.01 to +0.07)".
  - `PersonContentTest.aTinyLineShowsTwoDecimals`: `PersonLine.Holds(22, 0.04, 0.01, 0.07)` reads "Days with them tend to go with better mood: about +0.04 of a face (likely +0.01 to +0.07) · 22 days".
- [ ] **Step 2: Run** `./gradlew :core:ui:jvmTest :features:insights:jvmTest :features:people:jvmTest --max-workers=2 --continue` in the foreground. Expected: core/ui fails to compile (`signedFigures` is missing). Then, once the function exists with one decimal, the content tests fail with "+0.0".
- [ ] **Step 3: Implement** `signedFigures`, and use it in RowCard, WeekdayStrip (the cell number is `figures[0]`) and MoodLine.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit:** `fix(insights): a tiny difference that holds never reads +0.0 (#126)`.
