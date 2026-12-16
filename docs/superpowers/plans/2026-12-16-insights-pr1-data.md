# Insights PR 1 (data and statistics) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every number the Insights tab and the person-page line will show, computed and tested in `core/data`, with no UI.

**Architecture:** `InsightsDao` reads per-day facts in one read transaction (no schema change), and `InsightsRepository` returns them as `InsightsData`. Pure functions (`buildRows`, `personLine`, `calendarYear`, `trend`) turn that into results; the statistics (`StudentT`, `welch`, `benjaminiHochberg`) are plain Kotlin.

**Tech Stack:** Kotlin Multiplatform, Room KMP (`@Query` DAO), kotlinx-datetime, kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-16-insights-v1-design.md`

## Global Constraints

- No new dependency; the statistics are written in Kotlin.
- "Today" comes from `AppClock` only (never `Clock.System` and so on).
- Repositories return `DataResult<T>` (via `dataCall`) and rethrow `CancellationException`.
- Never log journal content or results.
- Only `entry_contacts` counts as being with someone; `entry_mentions` is never read here.
- Units: mood difference in faces = Δvalence / 0.5; energy difference in steps = Δenergy / 1.0.
- `MIN_DAYS = 14` on each side; Welch 95%; Benjamini–Hochberg at q = 0.05 over the rows tested in one view.
- Spans end today: `D90` = the last 90 days, `YEAR` = the last 365, `ALL` = from the first mood day.
- No schema change: `LatticeDatabase` stays at version 2 and only gains a DAO accessor.
- Every module keeps compiling for android, jvm, iosArm64 and iosSimulatorArm64.

## Review Focus

1. No data at all (a fresh install): every function returns empty results; nothing throws or divides by zero.
2. A side with zero variance (every with-day the same mood): Welch's standard error is 0; the row must be "No clear difference", never NaN or a crash.
3. Days with energy but no valence (and the reverse): a mood day needs a valence, an energy day needs an energy.
4. A tracker whose first event falls inside the span: days before it are in neither side.
5. Performance: about 1,400 days × 20 trackers computes `buildRows` in under 1 s on the JVM.

Each of these has a test in the task that owns it (marked RF1–RF5).

---

### Task 1: Student t distribution

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/insights/StudentT.kt`
- Test: `core/data/src/commonTest/kotlin/com/lattice/core/data/insights/StudentTTest.kt`

**Interfaces:**
- Produces: `object StudentT { fun cdf(t: Double, df: Double): Double; fun quantile(p: Double, df: Double): Double }`, with a real-valued `df > 0` (Welch's df is fractional).

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun quantilesMatchTables() {
    assertEquals(12.706205, StudentT.quantile(0.975, 1.0), 1e-4)
    assertEquals(2.570582, StudentT.quantile(0.975, 5.0), 1e-5)
    assertEquals(2.228139, StudentT.quantile(0.975, 10.0), 1e-5)
    assertEquals(2.042272, StudentT.quantile(0.975, 30.0), 1e-5)
}
@Test fun cdfMatchesTables() {
    assertEquals(0.949030, StudentT.cdf(2.0, 5.0), 1e-5)
    assertEquals(0.5, StudentT.cdf(0.0, 7.3), 1e-12)
    assertEquals(1 - StudentT.cdf(1.3, 9.0), StudentT.cdf(-1.3, 9.0), 1e-12)
}
@Test fun quantileInvertsCdf() {
    for (df in listOf(1.5, 5.88, 13.0, 200.0)) assertEquals(0.975, StudentT.cdf(StudentT.quantile(0.975, df), df), 1e-9)
}
```

- [ ] **Step 2:** Run `./gradlew :core:data:jvmTest --tests "*StudentTTest*" --max-workers=2`. Expected: FAIL (unresolved `StudentT`).
- [ ] **Step 3:** Implement `cdf` through the regularized incomplete beta (`I_x(df/2, 1/2)` with `x = df / (df + t²)`, a continued fraction plus a log-gamma, Lentz's method). Implement `quantile` by bisection or Newton on `cdf` to 1e-12.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(insights): Student t distribution`.

### Task 2: Welch interval and Benjamini–Hochberg

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/insights/Stats.kt`
- Test: `core/data/src/commonTest/kotlin/com/lattice/core/data/insights/StatsTest.kt`

**Interfaces:**
- Consumes: `StudentT`.
- Produces:
  - `data class Welch(val estimate: Double, val low: Double, val high: Double, val p: Double)`
  - `fun welch(with: List<Double>, without: List<Double>): Welch?`: the difference `mean(with) − mean(without)` with its 95% interval and two-sided p. It returns null when either side has fewer than 2 values or the standard error is 0.
  - `fun benjaminiHochberg(p: List<Double>, q: Double = 0.05): List<Boolean>`: which tests pass, in input order.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun welchOnKnownSamples() {
    val w = welch(listOf(1.0, 2.0, 3.0, 4.0, 5.0), listOf(2.0, 4.0, 6.0, 8.0, 10.0))!!
    assertEquals(-3.0, w.estimate, 1e-12)
    val se = 1.5811388; val df = 5.8823529
    assertEquals(-3.0 - StudentT.quantile(0.975, df) * se, w.low, 1e-6)
    assertEquals(-3.0 + StudentT.quantile(0.975, df) * se, w.high, 1e-6)
    assertEquals(2 * (1 - StudentT.cdf(3.0 / se, df)), w.p, 1e-9)
    assertTrue(w.p in 0.09..0.12)
}
@Test fun zeroVarianceIsNotTestable() { // RF2
    assertNull(welch(List(20) { 0.5 }, List(20) { 0.5 }))
    assertNull(welch(List(20) { 0.5 }, List(20) { -0.5 }))
}
@Test fun tooFewValues() { assertNull(welch(listOf(1.0), listOf(1.0, 2.0))) }
@Test fun bhStepUp() {
    assertEquals(listOf(true, false, false, false), benjaminiHochberg(listOf(0.01, 0.04, 0.03, 0.20)))
    assertEquals(listOf(true, true, true), benjaminiHochberg(listOf(0.01, 0.02, 0.03)))
    assertEquals(emptyList(), benjaminiHochberg(emptyList()))
}
```

- [ ] **Step 2:** Run `--tests "*StatsTest*"`. Expected: FAIL.
- [ ] **Step 3:** Implement both, using sample variance (n − 1) and the Welch–Satterthwaite df.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(insights): Welch interval and Benjamini–Hochberg`.

### Task 3: Reading the day facts

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/db/dao/InsightsDao.kt`
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/insights/InsightsData.kt`
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/insights/InsightsRepository.kt`
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/db/LatticeDatabase.kt` (add `abstract fun insightsDao(): InsightsDao`)
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/di/` (the common data module: `singleOf(::InsightsRepository)`)
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/insights/InsightsRepositoryTest.kt`

**Interfaces:**
- Produces (in `InsightsData.kt`):

```kotlin
data class TrackerDayFact(val total: Double, val valueSum: Double?) // total = sum(coalesce(value, 1)); valueSum = sum of non-null values, null if none
data class DayFacts(val date: LocalDate, val mood: Double?, val energy: Double?, val trackers: Map<Long, TrackerDayFact>)
data class InsightsData(
    val days: List<DayFacts>,                      // ascending, only days with at least one entry
    val trackers: List<TrackerEntity>,             // all, archived included
    val firstTrackerDay: Map<Long, LocalDate>,     // each tracker's first event day, over all time
    val firstContactDay: LocalDate?,               // first day any entry_contacts row exists, over all time
    val contactDays: Map<Long, Set<LocalDate>>,    // personId -> days with them, in range
)
```

  - `InsightsRepository(db: LatticeDatabase, clock: AppClock)`, with `suspend fun load(from: LocalDate, to: LocalDate): DataResult<InsightsData>`, inclusive and in one `readTransaction`.
  - `suspend fun firstMoodDay(): DataResult<LocalDate?>` (for `ALL`).
- The DAO uses `@Query` with `local_date BETWEEN :from AND :to` (ISO strings) and these reads:
  - per-day `avg(valence)` and `avg(energy)`;
  - per day and tracker, `sum(coalesce(value, 1))` and `sum(value)`;
  - per tracker, `min(local_date)` over all time;
  - `min(local_date)` over `entry_contacts` joined to `entries`;
  - distinct (person, day) from `entry_contacts`;
  - `min(local_date)` over entries with a valence.

- [ ] **Step 1: Write the failing tests.** Each uses `inMemoryTestDb()` and writes through `JournalRepository` (a check-in with a "with", an entry with `@name`, tracker taps with and without values).

```kotlin
@Test fun dayMeansIgnoreMissingValues()      // two entries, one valence 0.5/energy null, one 1.0/1.0 -> mood 0.75, energy 1.0
@Test fun trackerTotalsCountABareTapAsOne()  // value 6.5 + bare tap -> total 7.5, valueSum 6.5; only bare taps -> valueSum null
@Test fun mentionIsNeverContact()            // "@sam" entry only -> contactDays empty, firstContactDay null; a check-in "with" -> both set
@Test fun firstDaysSeeOutsideTheRange()      // firstTrackerDay and firstContactDay come from before `from`
@Test fun emptyJournal()                     // RF1: days empty, maps empty, firstContactDay null, firstMoodDay null
```

- [ ] **Step 2:** Run `--tests "*InsightsRepositoryTest*"`. Expected: FAIL.
- [ ] **Step 3:** Implement the DAO, the repository and the Koin binding.
- [ ] **Step 4:** Run. Expected: PASS. Also run `:core:data:compileCommonMainKotlinMetadata`. Expected: BUILD SUCCESSFUL, and no new schema JSON in `core/data/schemas/`.
- [ ] **Step 5:** Commit: `feat(insights): read per-day facts`.

### Task 4: The ranked rows

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/insights/InsightRows.kt`
- Test: `core/data/src/commonTest/kotlin/com/lattice/core/data/insights/InsightRowsTest.kt` (it builds `InsightsData` by hand)

**Interfaces:**
- Consumes: `InsightsData`, `welch`, `benjaminiHochberg`.
- Produces:

```kotlin
enum class Metric { MOOD, ENERGY }
enum class Span { D90, YEAR, ALL }
fun Span.start(today: LocalDate, firstMoodDay: LocalDate?): LocalDate? // D90 today-89, YEAR today-364, ALL firstMoodDay
sealed interface RowSubject {
    data class Tracker(val tracker: TrackerEntity, val atLeast: Double?) : RowSubject // atLeast set for VALUE rows only
    data class Weekday(val day: DayOfWeek) : RowSubject
}
data class InsightRow(val subject: RowSubject, val withDays: Int, val withoutDays: Int, val estimate: Double, val low: Double, val high: Double) // in faces or steps
data class ThinRow(val subject: RowSubject, val have: Int)        // have = the smaller side, < MIN_DAYS
data class InsightRows(val better: List<InsightRow>, val worse: List<InsightRow>, val unclear: List<InsightRow>, val thin: List<ThinRow>, val weekdaysHidden: Boolean)
const val MIN_DAYS = 14
fun buildRows(data: InsightsData, metric: Metric, span: Span): InsightRows // data already loaded for the span
fun mostEvenThreshold(values: List<Double>): Double?
```

Rules, all from the spec:
- **Population:** days with a mood (or an energy).
- **Trackers:** only days ≥ `firstTrackerDay`; a tracker with no events in the span is skipped.
  - TOGGLE and COUNT: had vs not.
  - VALUE: only days with a non-null `valueSum`, split at `mostEvenThreshold` (≥ t vs < t, ties to the lower t, t rounded to one decimal place).
- **Weekdays:** each against the rest, skipped in `D90` (`weekdaysHidden = true`).
- **Thin:** if a side < 14, it is a `ThinRow`. A null `welch` puts the row in `unclear`.
- **BH:** over the tested rows; passing rows go to better or worse by sign, the rest to `unclear`.
- **Order:** better descending by estimate, worse ascending, unclear by `withDays` descending.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun toggleThatHoldsUpIsBetterInFaces()          // 30 with-days alternating valence 0.5/1.0, 30 without alternating -0.5/0.0 -> better, estimate 2.0 (faces), low > 0
@Test fun countTrackerIsHadVsNot()                    // COUNT tracker, totals 3 on 20 days, none on 20 -> subject atLeast null, withDays 20
@Test fun fewerThanFourteenIsThin()                   // 13 with-days -> ThinRow(have = 13)
@Test fun populationStartsAtTheTrackersFirstDay()     // RF4: 100 earlier days without it, first event at day 101 -> withoutDays counts only days >= 101
@Test fun bareTapIsNotAValueDay()                     // VALUE tracker days with valueSum null are in neither side
@Test fun mostEvenThresholdPicksTheBalancedSplit() {
    assertEquals(7.0, mostEvenThreshold(listOf(5.0, 6.0, 6.0, 7.0, 7.0, 7.0, 8.0, 8.0)))
    assertEquals(2.0, mostEvenThreshold(listOf(1.0, 2.0, 3.0)))  // tie -> lower
    assertNull(mostEvenThreshold(listOf(4.0, 4.0, 4.0)))          // one distinct value: no split
}
@Test fun weekdaysHiddenIn90Days()                    // D90 -> no Weekday subjects anywhere, weekdaysHidden true; YEAR -> false
@Test fun aWeakRowAmongManyFallsToUnclear()           // one row with p ~ 0.04 (its own 95% range excludes 0) among 9 rows with no difference -> BH passes none -> it is in unclear
@Test fun energyUsesEnergyDaysAndSteps()              // RF3: valence-only days are not energy days; energy 1.0 vs 0.0 -> estimate 1.0 step
@Test fun noDataGivesEmptyRows()                      // RF1
@Test fun allTimeIsFast()                             // RF5: 1,400 days x 20 trackers, buildRows < 1,000 ms (measureTime)
```

- [ ] **Step 2:** Run `--tests "*InsightRowsTest*"`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(insights): ranked rows`.

### Task 5: Person line, calendar and trend

**Files:**
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/insights/PersonLine.kt`
- Create: `core/data/src/commonMain/kotlin/com/lattice/core/data/insights/CalendarTrend.kt`
- Test: `core/data/src/commonTest/kotlin/com/lattice/core/data/insights/PersonLineTest.kt`
- Test: `core/data/src/commonTest/kotlin/com/lattice/core/data/insights/CalendarTrendTest.kt`

**Interfaces:**
- Produces:

```kotlin
sealed interface PersonLine {
    data object None : PersonLine                                    // never marked "with"
    data class Thin(val have: Int) : PersonLine
    data class Unclear(val withDays: Int) : PersonLine
    data class Holds(val withDays: Int, val estimate: Double, val low: Double, val high: Double) : PersonLine // faces
}
fun personLine(data: InsightsData, personId: Long): PersonLine // mood only; population = mood days >= firstContactDay; one test, no BH (p < 0.05)
fun calendarYear(data: InsightsData, year: Int): Map<LocalDate, Face>  // Face.nearest(day mood); days without mood absent
data class TrendPoint(val start: LocalDate, val mean: Double?, val p25: Double?, val p75: Double?) // valence units
fun trend(data: InsightsData, span: Span, today: LocalDate): List<TrendPoint> // D90: 13 weeks ending today (oldest first); YEAR/ALL: calendar months
```

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun personNeverWithIsNone()
@Test fun personThinUnclearAndHolds()       // 9 with-days -> Thin(9); 20 identical-mean days -> Unclear(20); clear difference -> Holds, estimate in faces
@Test fun personIgnoresDaysBeforeFirstContact()
@Test fun calendarUsesNearestFace()          // day mood 0.3 -> GOOD, -0.8 -> AWFUL, no mood -> absent
@Test fun trendIs13WeeksFor90Days()          // size 13, last point's week ends today
@Test fun trendMonthWithoutMoodIsAGap()      // mean null, p25/p75 null
@Test fun trendQuartiles()                   // month with day means 1..8 (x0.1) -> p25/p75 by linear interpolation (0.275, 0.625)
```

- [ ] **Step 2:** Run `--tests "*PersonLineTest*" --tests "*CalendarTrendTest*"`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(insights): person line, calendar and trend`.

### Task 6: Docs and full check

**Files:**
- Modify: `CLAUDE.md` (core/data in the module list gains `insights/`; Rules: replace "Phase 1 shows no insights" with "Insights say only 'tends to go with', and only for rows that hold up (spec 2026-12-16)"; a short "Insights" section naming the population, MIN_DAYS, Welch and BH rules and `InsightsRepository`)

- [ ] **Step 1:** Edit CLAUDE.md as above.
- [ ] **Step 2:** Run `./gradlew :core:data:jvmTest :core:data:testAndroidHostTest :core:data:compileCommonMainKotlinMetadata --max-workers=2`, then `./gradlew lint --max-workers=2`, then `./gradlew assembleDebug --max-workers=2` (separately, with `--stop` between). Expected: all BUILD SUCCESSFUL.
- [ ] **Step 3:** Commit: `docs: insights in CLAUDE.md`.
