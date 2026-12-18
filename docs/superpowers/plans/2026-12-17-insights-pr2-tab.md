# Insights part 2: the tab (#58)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a fourth bottom-bar tab, **Insights**, that shows the ranked "tends to go with" list, the year-in-pixels calendar and the trend, all computed with part 1's merged `core/data/.../insights`. Tapping a tracker row opens search on that row's "with" side.

**Architecture:** branch `feature/insights-tab`, off main.
- A new module, `features/insights`, built like `features/settings`.
- Its view model reads all time once (`InsightsRepository.load(firstMoodDay, today)`) and keeps the `InsightsData`. Each span, metric or year change recomputes from it on `Dispatchers.Default`. Returning to the tab reads again.
- The screen is stateless (`InsightsContent(state, …)`), so it can be tested headless.
- Search gains an optional starting filter. Insights never depends on journal; `App.kt` joins them.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform 1.13 (resources, Canvas), Navigation (JetBrains), Koin, kotlin.test, `runComposeUiTest`.

**Spec:** `docs/superpowers/specs/2026-12-16-insights-v1-design.md` (approved). This is its PR split item 2, "The Insights tab: list, calendar, trend and search hand-off". The approved mockup is linked there. The person page line is part 3.

## Global Constraints

- The only claim wording is "tends to go with". No copy says or implies "causes", "makes you", "drains" or "boosts", except the footnote, which says "is not \"causes\"".
- The footnote, word for word: `"Tends to go with" is not "causes". Each row compares days with it to days without, in the span above, and shows only differences that hold up after checking every row. Tap a row to read those days.`
- Row text (style A):
  - a label;
  - `about +0.6 of a face (likely +0.3 to +0.9)` (Energy says `of a step`);
  - a range bar over ±1.5 units, with zero in the middle;
  - `118 days with · 232 without`.
- Spans: "90 days", "Year" (the default), "All time", each ending `AppClock.today()`. Metric: Mood (the default) or Energy.
- Weekday rows are not tappable. The 90-day view shows `Weekdays need the Year or All time view.` instead of weekday rows.
- Thresholds are shown, and passed to search, at no more than one decimal place.
- The calendar ignores the span picker. Its year arrows run from the first year with a mood to the current year, and it opens on the current year.
- The trend is always mood: by week for "90 days", by month otherwise, with a band from the 25th to the 75th percentile. Gaps break the line.
- Mood colours come from `LatticeTheme`: blue for good and orange for bad. Every pair of the five faces and "No check-in" differs in lightness (CIELAB L* at least 8 apart).
- Project rules:
  - `AppClock` is the only clock.
  - Nothing about journal content or results is logged.
  - Screen text goes in `composeResources` (counts use `<plurals>`, and every form keeps its number).
  - Space with `Spacing` and colour from `MaterialTheme`, plus the new mood colours.
  - `EmptyState` is for an empty journal.
  - Every module targets android, jvm, iosArm64 and iosSimulatorArm64.
- Gradle: one invocation at a time, `--max-workers=2`, then `./gradlew --stop`. Never run lint in the same invocation as `assembleDebug`.

## Review Focus

1. **Small numbers keep their sign.**
   - An estimate or range end that rounds to 0.0 shows as `+0.0` or `−0.0`, following the value itself. A better row never shows a minus.
   - Signs use U+2212 `−`, and a half rounds away from zero.
   - Pinned by Task 3's `signedTenthsKeepsTheSign`.
2. **A fast double tap on a row opens search once.** Pinned by Task 2's `openSearchTwiceOpensItOnce`.
3. **Process death on Insights restores the span, metric and year.** Back from search returns to the same view. Pinned by Task 4's `aRestoredViewKeepsItsChoices`.
4. **The tab, shown again the next day, uses the new today.** Spans end on the new date. Pinned by Task 4's `refreshReadsTheNewToday`.
5. **No copy breaks the wording rule**, including any added later. Pinned by Task 5's `noCopySaysCauses`, which scans `strings.xml`.

---

### Task 1: Mood colours in the theme

**Files:**
- Create: `core/ui/src/commonMain/kotlin/com/lattice/core/ui/theme/MoodColors.kt`
- Modify: `core/ui/.../theme/Theme.kt` (provide them)
- Test: `core/ui/src/jvmTest/kotlin/com/lattice/core/ui/theme/MoodColorsTest.kt`

**Interfaces:**
- Produces:
  - `@Immutable data class MoodColors(val awful: Color, val bad: Color, val meh: Color, val good: Color, val great: Color, val none: Color)`, with `fun of(face: Face): Color`.
  - `val darkMoodColors` and `val lightMoodColors`.
  - `val LocalMoodColors = staticCompositionLocalOf { darkMoodColors }`.
  - `LatticeTheme` wraps its content in `CompositionLocalProvider(LocalMoodColors provides if (darkTheme) darkMoodColors else lightMoodColors)`.
- The five faces share one palette in both themes: awful `#7A2E05`, bad `#B8641A`, meh `#8A949E`, good `#5CB8E8`, great `#BAE6FD`. Only `none` differs: dark `#1B242D`, light `#D5C7BA`. (The mockup's own values fail the lightness rule, because its awful and meh are about 1 L* apart.)

- [ ] **Step 1: Write the failing test** `everyMoodColourDiffersInLightness`. For `darkMoodColors` and `lightMoodColors`, compute CIELAB L* of all six colours (sRGB → linear → Y = 0.2126R + 0.7152G + 0.0722B → L* = 116·∛Y − 16, with the linear branch below Y = 0.008856). Assert that every pair is at least 8 apart. Also assert `goodIsBlueAndBadIsOrange`: `good.blue > good.red` and `bad.red > bad.blue`.
- [ ] **Step 2: Run** `./gradlew :core:ui:jvmTest --tests "*MoodColorsTest*" --max-workers=2`. Expected: compile failure (no `MoodColors`).
- [ ] **Step 3: Implement** `MoodColors.kt` and the provider in `Theme.kt`. If a value misses the 8-L* rule, adjust only its lightness and ledger the new hex.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): mood colours in the theme (#58)`.

### Task 2: Search can open with a filter

**Files:**
- Modify: `features/journal/.../JournalNavigation.kt` (`SearchDestination`, new `openSearch`)
- Modify: `features/journal/.../search/SearchViewModel.kt` (`restore()`)
- Modify: `shared/.../App.kt:143` (`SearchDestination()`)
- Test: `features/journal/src/jvmTest/.../search/SearchViewModelTest.kt`, `.../NavOptionsTest.kt`

**Interfaces:**
- Produces:
  - `@Serializable data class SearchDestination(val filter: String? = null)`. Its route argument `filter` is a `SearchFilter` as JSON.
  - `fun NavController.openSearch(filter: SearchFilter)`. It navigates to `SearchDestination(Json.encodeToString(filter))` only when search is not already on top, so a second tap is a no-op.
- `restore()` order: the saved `search_filter` (process death after edits) wins. If there is none, use the route's `filter`; if that is missing, `SearchFilter()`. Undecodable JSON falls to the next source.

- [ ] **Step 1: Write the failing tests**
  - `aStartingFilterIsApplied`: a handle holding `"filter"` = JSON of `SearchFilter(trackers = listOf(TrackerCondition(id, TrackerTest.Had)), dates = DateRange(d1, d2))` gives `state.filter` equal to that filter, and finds the seeded entry inside the dates.
  - `aSavedFilterWinsOverTheStartingOne`: a handle holding both keys gives the saved one.
  - `openSearchTwiceOpensItOnce`: in NavOptionsTest, from a start destination, call `nav.openSearch(f)` twice. The back stack holds one `SearchDestination`.
- [ ] **Step 2: Run** `./gradlew :features:journal:jvmTest --tests "*SearchViewModelTest*" --tests "*NavOptionsTest*" --max-workers=2`. Expected: compile failure (`openSearch`, `SearchDestination()` with an argument).
- [ ] **Step 3: Implement** the changes. Change every `SearchDestination` use to the class form: `composable<SearchDestination>`, `hasRoute<SearchDestination>()`, `navigate(SearchDestination())` in App.kt and NavOptionsTest.
- [ ] **Step 4: Run** the same command. Expected: PASS, with the rest of both classes still green.
- [ ] **Step 5: Commit** `feat(journal): search can open with a starting filter (#58)`.

### Task 3: The insights module and its row text

**Files:**
- Create: `features/insights/build.gradle.kts`. Copy settings' file, but drop `:core:ai`, use namespace and Res package `com.lattice.features.insights`, and keep the `test` lifecycle task.
- Modify: `settings.gradle.kts` (`include(":features:insights")`)
- Create: `features/insights/src/commonMain/composeResources/values/strings.xml`
- Create: `features/insights/src/commonMain/kotlin/com/lattice/features/insights/RowText.kt`
- Create: `features/insights/src/jvmTest/.../Resolve.kt` (copy of journal's `english()`, package `com.lattice.features.insights`), and `RowTextTest.kt`

**Interfaces:**
- Consumes: `InsightRow`, `RowSubject` and `Span` from `com.lattice.core.data.insights`, and `SearchFilter`, `TrackerCondition`, `TrackerTest` and `DateRange` from `com.lattice.core.data.search`.
- Produces (all `internal`, pure):
  - `fun signedTenths(x: Double): String`: one decimal place, half away from zero, with the sign of `x` (`+`, U+2212 `−`, or none for exactly 0).
  - `fun plainTenths(x: Double): String`: a threshold. It drops a trailing `.0`, so `7.0` → `"7"` and `7.5` → `"7.5"`.
  - `fun rangeFraction(x: Double): Float`: `(x / 1.5 + 1) / 2`, clamped to 0..1.
  - `fun InsightRow.searchFilter(from: LocalDate, to: LocalDate): SearchFilter?`. A tracker row gives `TrackerCondition(tracker.id, atLeast?.let(TrackerTest::AtLeast) ?: TrackerTest.Had)` with `dates = DateRange(from, to)`. A weekday row gives `null`.
  - `@Composable fun RowSubject.label(): String`:
    - a tracker is `"<emoji> <label>"`;
    - a VALUE row uses `insights_value_label` `"%1$s or more %2$s"`, where %1 is `plainTenths(t)` plus `" <unit>"` when the unit is set;
    - a weekday is `stringArrayResource(Res.array.insights_weekdays)[day.ordinal]`, Monday first.
- Strings (word for word):
  - `insights_span_90` "90 days", `insights_span_year` "Year", `insights_span_all` "All time"
  - `insights_mood` "Mood", `insights_energy` "Energy"
  - `insights_better_mood` "Tends to go with better mood" and `insights_better_energy` "Tends to go with better energy"; `insights_worse_mood` and `insights_worse_energy` likewise
  - `insights_nothing_clear` "Nothing clear yet in this span."
  - `insights_unclear` "No clear difference"; plurals `insights_unclear_item` "%1$s · %2$d day" / "%1$s · %2$d days"
  - `insights_thin` "Not enough days yet", `insights_thin_item` "%1$s (%2$d of %3$d)"
  - `insights_none` "None"
  - `insights_weekdays_hidden` "Weekdays need the Year or All time view."
  - `insights_estimate_mood` "about %1$s of a face (likely %2$s to %3$s)", `insights_estimate_energy` "about %1$s of a step (likely %2$s to %3$s)"
  - plurals `insights_row_days` "%1$d day with · %2$d without" / "%1$d days with · %2$d without" (keyed by days with)
  - `insights_footnote` (Global Constraints)
  - `insights_calendar` "Mood by day", `insights_previous_year` "Previous year", `insights_next_year` "Next year", `insights_no_checkin` "No check-in"
  - `insights_trend_week` "Average mood, by week", `insights_trend_month` "Average mood, by month", `insights_trend_described` "%1$s, with the spread of days as a band"
  - `insights_empty` "Check in for a few weeks and Insights will start to fill in."
  - `insights_failed` "Couldn't load insights.", `insights_try_again` "Try again"
  - string-arrays `insights_weekdays` (Monday … Sunday), `insights_month_initials` (J … D) and `insights_months` (Jan … Dec)

- [ ] **Step 1: Write the failing tests** in `RowTextTest`:
  - `signedTenthsKeepsTheSign`: `0.6`→`"+0.6"`, `-0.3`→`"−0.3"`, `0.04`→`"+0.0"`, `-0.04`→`"−0.0"`, `0.25`→`"+0.3"`, `-0.25`→`"−0.3"`, `0.0`→`"0.0"`, `1.0`→`"+1.0"`.
  - `plainTenthsDropsAZero`: `7.0`→`"7"`, `7.5`→`"7.5"`, `7.46`→`"7.5"`.
  - `rangeFractionClamps`: `-1.5`→0f, `0.0`→0.5f, `1.5`→1f, `3.0`→1f, `-9.0`→0f.
  - `aToggleRowSearchesHad`, `aValueRowSearchesAtLeastItsThreshold` (`atLeast = 7.0` → `AtLeast(7.0)`), `aWeekdayRowHasNoSearch` (null).
- [ ] **Step 2: Run** `./gradlew :features:insights:jvmTest --max-workers=2`. Expected: compile failure (no `RowText.kt`).
- [ ] **Step 3: Implement** the module files and `RowText.kt`.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(insights): the module and its row text (#58)`.

### Task 4: The view model

**Files:**
- Create: `features/insights/.../InsightsViewModel.kt`, `.../di/InsightsKoinModule.kt`
- Test: `.../InsightsViewModelTest.kt`, `.../di/InsightsKoinModuleTest.kt`

**Interfaces:**
- Consumes: `InsightsRepository.load(from, to)` and `firstMoodDay()`; `buildRows(data, metric, span)`, `calendarYear(data, year)`, `trend(data, span, today)` and `Span.start(today, firstMoodDay)`; and `AppClock.today()`.
- Produces:
  ```kotlin
  data class InsightsUiState(val span: Span = Span.YEAR, val metric: Metric = Metric.MOOD, val year: Int, val view: InsightsView = InsightsView.Loading)
  sealed interface InsightsView {
      data object Loading : InsightsView
      data object Empty : InsightsView            // no mood day yet
      data object Failed : InsightsView
      data class Ready(
          val rows: InsightRows, val from: LocalDate, val to: LocalDate,   // the span, for search
          val years: IntRange, val calendar: Map<LocalDate, Face>, val trend: List<TrendPoint>,
      ) : InsightsView
  }
  class InsightsViewModel(handle: SavedStateHandle, repo: InsightsRepository, clock: AppClock) : ViewModel() {
      val state: StateFlow<InsightsUiState>
      fun refresh()                      // read again (the screen calls it on each ON_RESUME)
      fun setSpan(span: Span); fun setMetric(metric: Metric); fun showYear(year: Int)   // year clamped to years
  }
  val insightsModule = module { viewModelOf(::InsightsViewModel) }
  ```
- Saved state: `insights_span` and `insights_metric` (enum names) and `insights_year` (Int). A missing or unknown value falls back to the default.
- `refresh()`:
  1. Read `today` from the clock. If `firstMoodDay()` is null, show `Empty`. Otherwise `load(firstMoodDay, today)`.
  2. Keep the data. On `Dispatchers.Default`, compute rows from a copy whose `days` lie in `span.start(today, firstMoodDay)..today`, and the trend from that copy.
  3. Compute the calendar from all the data.
  4. Any `DataResult.Error` shows `Failed`. A newer request always wins (`collectLatest` or a job that is cancelled).
- `setSpan` and `setMetric` recompute from the kept data without reading again. `showYear` recomputes only the calendar.

- [ ] **Step 1: Write the failing tests.** Use `inMemoryLatticeDatabase()` with check-ins saved through `JournalRepository`, as in `InsightsRepositoryTest`; a `FixedAppClock`; and `Dispatchers.setMain(Unconfined)`.
  - `anEmptyJournalIsEmpty`.
  - `aJournalIsReadyOnTheYearView`: span YEAR, metric MOOD, year = today's year, `years` from the first mood year.
  - `theNinetyDayViewHidesWeekdays`: `setSpan(D90)` gives `rows.weekdaysHidden`, `from = today − 89`, and the handle holds `"D90"`.
  - `aRestoredViewKeepsItsChoices`: a handle with `D90`/`ENERGY`/a year gives those values with no setter called.
  - `refreshReadsTheNewToday`: with a movable clock (settings' `MovableClock` pattern, copied into this module's tests), move a day, `refresh()`, and `to` is the new today.
  - `aFailedReadShowsFailed`: close the database before `refresh()`.
  - `showYearStaysInRange`: a year outside `years` is clamped.
  - `insightsModuleVerifies` (Koin `verify`, with `InsightsRepository`, `AppClock` and `SavedStateHandle` as extra types).
- [ ] **Step 2: Run** `./gradlew :features:insights:jvmTest --max-workers=2`. Expected: compile failure.
- [ ] **Step 3: Implement** the view model and the Koin module.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(insights): the view model (#58)`.

### Task 5: The screen

**Files:**
- Create: `features/insights/.../InsightsScreen.kt` (`InsightsScreen(vm)` and the stateless `InsightsContent`), `.../RowCard.kt`, `.../MoodCalendar.kt`, `.../TrendChart.kt`
- Create: `features/insights/.../InsightsNavigation.kt`
- Test: `.../InsightsContentTest.kt`, `.../CopyTest.kt`

**Interfaces:**
- Consumes: Task 3's text helpers, Task 4's state, `LocalMoodColors`, `Face.label()`, `EmptyState` and `Spacing`.
- Produces:
  - `@Serializable object InsightsDestination`.
  - `fun NavGraphBuilder.insightsScreen(onSearch: (SearchFilter) -> Unit)`. Its composable calls `vm.refresh()` from `LifecycleEventEffect(ON_RESUME)`, as `CheckInScreen` does.
  - `@Composable internal fun InsightsContent(state: InsightsUiState, onSpan: (Span) -> Unit, onMetric: (Metric) -> Unit, onYear: (Int) -> Unit, onSearch: (SearchFilter) -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier)`.
- Layout, top to bottom, as in the mockup: the "Insights" title (`headlineMedium`) and two segmented rows (`SingleChoiceSegmentedButtonRow`) for span and metric.
  - Then by state:
    - **Loading:** a centred `CircularProgressIndicator`.
    - **Empty:** `EmptyState(insights_empty)`.
    - **Failed:** the message and a "Try again" button.
  - **Ready:**
    1. Better and worse: a title, then rows or "Nothing clear yet in this span.".
    2. "No clear difference" and "Not enough days yet": one text line each, items joined by `"   ·   "`, or "None".
    3. The weekdays line when hidden, then the footnote.
    4. The calendar: 12 columns by 31 cells, each `LocalMoodColors.current.of(face)` or `none`, with the year arrows (`‹` `›`) disabled at the ends of `years` and a legend.
    5. The trend.
  - A tracker row is a clickable card that calls `onSearch(row.searchFilter(from, to)!!)`. A weekday row is the same card with no click.
  - The range bar is a 12 dp `Canvas`: a track, a zero tick at 0.5, the range from `rangeFraction(low)` to `rangeFraction(high)`, and a dot at the estimate. Better rows use `good` and worse rows use `bad`.
  - The trend chart is a `Canvas`:
    - y runs from valence −1 to 1, with the five `Face.label()`s at their gridlines;
    - the band is p25 to p75 and the line is the means; a null point breaks both;
    - the x labels are the first and last point's start (`insights_months` plus the year for months, or the month alone for weeks);
    - `semantics { contentDescription = <insights_trend_described> }`, with the string read first.
  - The calendar column gets `contentDescription` "Mood by day, <year>".
  - The column scrolls (`verticalScroll`). The tab gets no `SubPageScaffold`.

- [ ] **Step 1: Write the failing tests** (`runComposeUiTest`, `LatticeTheme`, English locale):
  - `aBetterRowReadsInStyleA`: a Ready state with one better TOGGLE row (estimate 0.6, range 0.3..0.9, 118/232) shows `"🏃 exercise"`, `"about +0.6 of a face (likely +0.3 to +0.9)"` and `"118 days with · 232 without"`.
  - `tappingATrackerRowSearchesItsWithSide`: the click records a filter equal to `row.searchFilter(from, to)`.
  - `aWeekdayRowIsNotTappable`: `assertHasNoClickAction()` on the Monday row.
  - `energySaysEnergyAndStep`: the titles say "energy", and the row says "of a step".
  - `theNinetyDayViewExplainsWeekdays`.
  - `emptyAndFailedStatesRead`: the empty sentence, and "Try again" calling `onRetry`.
  - `noCopySaysCauses` (CopyTest): read `src/commonMain/composeResources/values/strings.xml`. No string contains "makes you", "drains", "boosts" or "cause" except `insights_footnote`.
- [ ] **Step 2: Run** `./gradlew :features:insights:jvmTest --max-workers=2`. Expected: compile failure.
- [ ] **Step 3: Implement** the screen files and navigation.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(insights): the tab's screen (#58)`.

### Task 6: The fourth tab, wiring and docs

**Files:**
- Modify: `shared/build.gradle.kts`, `app/build.gradle.kts` (`implementation(project(":features:insights"))`)
- Modify: `shared/.../App.kt`:
  - add the tab between People and Settings: `📊`, label `tab_insights` "Insights" in shared's strings, and `onInsightsTab` in the bar's condition;
  - add `insightsScreen(onSearch = { navController.openSearch(it) })`.
- Modify: `app/.../di/AppKoinModule.kt` (`allModules` += `insightsModule`)
- Modify: `CLAUDE.md`:
  - a `features/insights/` line in Modules;
  - in Verification, add `:features:insights:jvmTest :features:insights:compileCommonMainKotlinMetadata`;
  - in Insights, a paragraph on the tab;
  - in Search, the starting filter.
- Test: the full verification (below) and an S10 check

- [ ] **Step 1: Make the changes**, then run `./gradlew :shared:compileCommonMainKotlinMetadata :app:compileDebugKotlin --max-workers=2`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 2: Run** CLAUDE.md's full verification command, split into one test run, then `lint`, then `assembleDebug`, each followed by `--stop`. Then run the aapt2 no-network check. Expected: all succeed.
- [ ] **Step 3: S10 check** (`ANDROID_SERIAL=R58M41QQW2E`): install the debug APK and open Insights.
  - Switch the span and the metric, and step the calendar years back and forward.
  - "All time" should appear in well under a second (the spec's performance limit, about 1,400 days and 20 trackers).
  - Tap a tracker row: search opens with the tracker and dates chips, and Back returns to Insights on the same span.
  - Remove `/sdcard/ui.xml` afterwards.
- [ ] **Step 4: Commit** `feat: the Insights tab (#58)`.
