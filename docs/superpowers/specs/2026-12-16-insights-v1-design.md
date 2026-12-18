# Insights v1 design (#58)

Phase 3 of `2026-12-04-lattice-design.md`. Mockup (approved): https://claude.ai/artifact/MDGf86xgGTECtdMbMPqzew

## Intent

The owner's own questions come first. Which activities, and which days of the week, tend to go with better or worse mood and energy? Are they happier on days they see a particular person? After those come the Daylio-style basics: a year-in-pixels calendar and a trend.

Every claim must survive the owner's own common sense. It states how big the difference is and how sure that is, it is never drawn from a handful of days, and it never says "causes". The first insight the app has ever shown must be one the owner can trust, or the whole screen loses its value.

## Goals

- A new **Insights** tab, the fourth in the bottom bar (Journal, People, Insights, Settings), laid out top to bottom:
  1. A **span picker**: "90 days", "Year" (the default; the last 365 days) and "All time", each ending today.
  2. A **Mood / Energy switch** (Mood is the default).
  3. A **caveat card** (tinted, with ℹ️), read before any claim: "Tends to go with" is not "causes". Each row compares days with it to days without, in the span above, and shows only differences that hold up after checking every row. Tap a row to read those days. (Moved here from below the lists on #122: at the bottom it was easy to miss.)
  4. **"Tends to go with better mood"**: one row per tracker whose difference holds up (rules below), largest first.
  5. **"Tends to go with worse mood"**: the same, most negative first. With the switch on Energy, both titles say "energy".
  6. **"By day of the week"**: one line of seven cells, Monday first. A weekday whose difference holds up shows it ("−0.3"), tinted like the range bars; any other day shows a dot. Weekdays are tested and corrected with every other row, but shown only here, never among the rows or the folded lists (on #122: mixed in, they read as a different kind of thing). Not tappable. The 90-day view shows the "Weekdays need the Year or All time view." line instead.
  7. **"No clear difference · N"**: the rows that were tested and did not hold up, folded under that count; a tap lists them one per line, the label on the left and "N days" on the right. With none it reads "No clear difference: none".
  8. **"Not enough days yet · N"**: the rows short of the minimum, folded the same way, each with "N of 14" on the right.
  9. **"Mood by day"**: a year in pixels for one calendar year. Year arrows run from the first year with data to the current year. A legend lists the five faces and "No check-in". The calendar ignores the span picker.
  10. **The trend**: average mood by week for "90 days", and by month for "Year" and "All time". A band shows the middle half of that period's days.
- **Row text** (owner's choice, style A):

  ```
  🏃 exercise
  about +0.6 of a face (likely +0.3 to +0.9)
  [range bar against a zero mark]
  118 days with · 232 without
  ```

  Energy rows say "of a step". The range bar spans ±1.5 units, with zero in the middle.
- **Tapping a tracker row** opens search on the "with" side of that row (`Had`, or `AtLeast(t)` for a VALUE row, dates = the span), so the owner can read the entries behind the claim. This is a reading aid, not an exact replay. Search lists entries, not days; it includes days with no mood; and it counts a bare tap as 1 (for count and toggle trackers only since #124: a value tracker's conditions sum real values, as the row does). Small differences are accepted, and `SearchFilter` does not change (my call after review). Weekday rows are not tappable, because search has no weekday filter.
- **Person page** (owner's choice): one "Days with them" line, mood only, over all days since "with" began (no span and no switch). It has three states:
  - Holds up: "Days with them tend to go with better mood: about +0.5 of a face (likely +0.1 to +0.9) · 22 days" (or "worse mood").
  - Tested but does not hold up: "No clear difference in mood on days with them · 22 days".
  - Too few: "Not enough days yet (9 of 14)".

  The line shows only for someone who has been marked "with" at least once.

## Non-goals

- Places (`~place`) and contexts (`+context`) as rows (owner's choice).
- People in the Insights list. The original design's rule holds: a mood-around-a-person number lives only on that person's page (owner's choice).
- Health Connect. It is Phase 4, but see "Built for Health Connect" below.
- Next-day effects (for example, last night's alcohol against today's mood), and comparisons of two things together.
- Notifications, widgets or digests carrying any insight.
- Caching or storing results. The numbers are recomputed whenever the tab is shown (owner's choice: compute in Kotlin on open).

## Anti-goals (it fails if these happen)

- Any copy that says or implies "causes", "makes you", "drains" or "boosts". The only claim wording is "tends to go with".
- A row shown under better or worse that would not hold up: fewer than 14 days on either side, or a range that touches zero after the many-rows correction.
- A mention (`@name`) counting as being with someone. Only `entry_contacts` (an explicit "with") counts.
- Years of imported Daylio days counting as "without" for a tracker or person that did not exist then (see the Population rules).
- Ranking people against each other anywhere.

## Definitions

These are the numbers every part of the screen shares.

- **A day** is an entry's `local_date`, as in search and the timeline.
- **A day's mood** is the mean `valence` of that day's entries that have one. **A day's energy** is the mean `energy` of the entries that have one. A day with no valence is not a mood day, and a day with no energy is not an energy day.
- **Units:**
  - **Mood:** one face is 0.5 valence (`Face`: −1, −0.5, 0, 0.5, 1), so a difference in faces is the difference in valence ÷ 0.5.
  - **Energy:** one step is 1.0 (`EnergyStep`: −1, 0, 1), so a difference in steps is the difference in energy ÷ 1.0.
- **A tracker's day total** is `sum(coalesce(value, 1))` over that day's `tracker_events`. A tap without a value counts 1, exactly as in `JournalRepository.trackerDay` and the search query.
- **Population:** the days in the span that are mood days (or energy days, with the switch on Energy), cut further for each row:
  - **Trackers:** only from the day of the tracker's first event onward. A tracker created last month is never compared with years when it did not exist.
  - **A person (person page):** only from the first day any "with" was ever recorded for anyone. Imported Daylio days carry no people, and counting them as "without" would be false.
  - **Weekdays:** every day in the population.
  - Archived trackers count. Trackers with no events in the span are left out.
- **The two sides of each row:**
  - **TOGGLE:** days with at least one event against days with none.
  - **COUNT:** like a toggle: days with at least one event against days with none. Comparing amounts of a count is left for later (my call after review: a median split there either empties one side or quietly turns the row into "a lot against a little").
  - **VALUE:** only days with at least one non-null value; the day's value is the sum of its non-null values, and a bare tap without a value does not make a value day. The threshold `t` is the distinct day value that splits those days most evenly, with ties going to the lower value. The row compares days at or above `t` ("7 h or more 😴 sleep", in the tracker's unit) with days below it. If no threshold leaves 14 days on each side, the row is "Not enough days yet". The label always names the threshold, never a vague "usual".
  - **Weekday:** that weekday against all the other days. Weekday rows are left out of the 90-day view, where no weekday can reach 14 days; that view shows one line instead: "Weekdays need the Year or All time view."
  - **Person:** days with at least one `entry_contacts` row for them against days without.

  Thresholds are shown and passed to search to at most one decimal place.
- **Minimum:** both sides need at least 14 days. A row with fewer goes under "Not enough days yet" as "N of 14", where N is the smaller side.
- **The estimate** is the difference in means (days with minus days without), in faces or steps. **The range** is Welch's two-sample 95% interval.
- **The many-rows correction:** Benjamini–Hochberg at q = 0.05, over every row that met the minimum in the current view (one span and one metric). The Welch p-value of each such row goes in. A row is better or worse only if it passes BH. Its range then excludes zero, which keeps the displayed range consistent with the claim. A row that is tested and does not pass goes to "No clear difference". The person page uses one test (that person, the same span and metric), so no correction applies there.
- **Calendar colour:** `Face.nearest(day's mean valence)`. A day with no mood is "No check-in". The five colours must differ in lightness as well as hue, blue for good and orange for bad as in the mockup, taken from `LatticeTheme` and added there as mood colours.
- **Trend:** the mean of the day means for each week (the last 13 weeks, ending today) or month. The band runs from that period's 25th to 75th percentile of day means. A period with no mood days leaves a gap in the line.

## Approaches considered

1. **Compute in Kotlin on open (chosen).** One read returns each day's facts, and plain Kotlin does the statistics off the main thread. It is easy to test against known numbers, needs no schema change, and a new data source only adds facts.
2. **Sums in SQL.** Faster on huge data, but harder to test, and it would repeat search's per-day rules in a second place. Rejected.
3. **Precompute and store.** The tab would open instantly, but it needs a migration and backup rules, and it can go stale. At a few thousand days it is not worth it. Rejected.

## Built for Health Connect

The statistics take a list of **day facts**, `DayFacts(date, mood: Double?, energy: Double?, facts: Map<FactKey, Double>)`, and never know where a fact came from. Trackers are one source. Health Connect (Phase 4) will add sleep, steps, heart rate and exercise as further facts. Each becomes a VALUE-like row ("8,000 or more steps") with no new kind of row and no change to the rules.

## Constraints

- Project rules apply: `AppClock` is the only clock (for "today"); repositories return `DataResult` and rethrow `CancellationException`; nothing is logged about journal content or results; screens are built from `core/ui` (`SubPageScaffold` is not needed for a tab; use `EmptyState`, `Spacing` and the theme); screen text goes in `composeResources` strings, and counted text uses `<plurals>`.
- The CLAUDE.md copy rule "Phase 1 shows no insights" is replaced by the wording rules above.
- No new dependency for statistics. The Student-t CDF and quantile are written in Kotlin (via the regularized incomplete beta function) and tested against published values.
- Performance: an all-time view (about 1,400 days and 20 trackers) computes in well under a second on the S10. It runs on `Dispatchers.Default`, with a loading state.
- Every module still targets android, jvm, iosArm64 and iosSimulatorArm64.
- PRs stay under about 100 files.

## Structure (proposal)

- `core/data/.../insights/`:
  - `InsightsRepository.dayFacts(from, to)`: one read of per-day mood and energy means, tracker day totals and contact days, plus each tracker's and the contacts' first day.
  - The pure statistics: `Welch`, `StudentT`, `BenjaminiHochberg`.
  - `buildRows(facts, metric, span)`, `calendar(year)` and `trend(span)`.
  - All of it is pure functions with JVM tests.
- `features/insights/`: `InsightsDestination`, the screen, the view-model (span and metric in `SavedStateHandle`) and `insightsModule`.
- `shared/App.kt`: the fourth tab.
- `features/people` (the person page): the "Days with them" line. The repository returns the row and the screen only formats it.
- Search hand-off: `SearchDestination` gains an optional starting filter (JSON, as `MoreFiltersDestination` already passes one).

PR split:
1. The data and statistics in `core/data`, with tests.
2. The Insights tab: list, calendar, trend and search hand-off.
3. The person page line.

## Review

A builder read this doc cold. Its four questions were settled as follows:
1. **COUNT and VALUE splits:** COUNT rows are had-against-not. VALUE rows split at the most even threshold over value days (see the sides of each row above).
2. **Person page:** mood, all time, three states (owner's choice).
3. **Weekdays in the 90-day view:** left out, with one explanatory line.
4. **Search hand-off:** approximate. It opens the "with" side and `SearchFilter` does not change.

## Left to the builder

- Exact copy for the loading and error states, and the empty state ("Check in for a few weeks and Insights will start to fill in.", or similar, without "causes").
- The mood colour values, within the lightness rule above.
- Whether the calendar opens on the current year or on the last year with data (prefer the current year).
- The search hand-off's back behaviour (back returns to Insights).
