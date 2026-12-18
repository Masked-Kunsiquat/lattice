# A value tracker's search condition counts real values only (#124)

## Why

When an Insights row for a value tracker (Sleep, say: "7.5 h or more 😴 Sleep") hands off to search, the two disagree about bare taps.

- **Insights** splits days by the sum of their real values. A `#sleep` with no hours is not a value day: the spec says "a bare tap without a value does not make a value day".
- **Search's** "at least" and "under" use the day's total, where a tap with no value counts as 1, the way "Today so far" counts.

So a day with `#sleep(6)` plus a bare `#sleep` totals 7 in search and matches "7 or more", though Insights put it on the "without" side. A day with only bare taps matches "at least 1" and "under 7", though it holds no hours at all. The same is wrong when someone picks "Sleep at least 7" by hand: a bare tap is never an hour.

## Goal and non-goals

- **Goal:** for a VALUE tracker, `TrackerTest.AtLeast(n)` and `Below(n)` compare the sum of the day's *real* values. A day whose events for it carry no value matches neither.
- **Unchanged:**
  - Count and toggle trackers still count a bare tap as 1.
  - `Had` and `DidNotHave` look only at whether there was an event.
  - The Insights hand-off code, the chips and their wording, and the "Today so far" line.
- **Anti-goal:** two conditions that read the same and mean different things.

## Approaches

1. **A new `TrackerTest.ValueAtLeast`, used only by the hand-off.** This is the issue's first idea. It needs a second chip that reads the same as "at least", and a hand-picked "Sleep at least 7" would keep counting bare taps. Rejected because of the anti-goal.
2. **Make Insights count a bare tap as 1.** Wrong for hours: the issue rules it out.
3. **(Chosen) Let the tracker's kind decide the sum, in the one query builder.** For a VALUE tracker, "at least" and "under" sum `te.value` (SQL `sum` skips nulls; a day with no value gives null, which matches neither comparison). For count and toggle trackers, they sum `coalesce(te.value, 1)` as today. This gives one meaning per tracker and no new filter or copy, and the hand-off already agrees.

The owner approved starting #124 on the recommendation of a "real values only" condition with today's chip wording. Approach 3 delivers that without a second condition type. That is my call.

## The how

- **`SearchQuery.kt`:** the per-day tracker subquery joins `trackers` and sums `CASE WHEN tr.kind = ? THEN te.value ELSE coalesce(te.value, 1) END`. The kind's stored form is bound as a value from `Converters().trackerKindToDb(TrackerKind.VALUE)`, never written into the SQL by hand.
- **Docs:**
  - `TrackerTest`'s KDoc.
  - `searchFilter`'s KDoc in RowText. It stays approximate only because search lists entries, not days.
  - CLAUDE.md's Search section ("a tap with no value counting 1" becomes per kind).
- **Tests:** `SearchRepositoryTest`.
  - A value-tracker day with 6 h plus a bare tap doesn't match "at least 7" and does match "under 7".
  - A day with only a bare sleep tap matches neither "at least 1" nor "under 7".
  - The existing count-tracker cases stay as they are.

## Left to the builder

Test names, and where in `SearchRepositoryTest` the case sits.
