# Journal search: design (#39)

## Why

The journal is growing: the Daylio import alone brought years of check-ins. Finding something now means scrolling the timeline. The owner wants to search it the way they remember it: by a word, a person, a place, a mood, a tracker or a date. Examples: "when did I last see Mira?", "low-mood days after under 6 hours of sleep".

## Goals

- Typed words find entries and check-ins whose text contains them. Matching ignores case and accents, and each word also matches longer words that start with it (`run` finds `running`).
- Filters narrow results by:
  - person (with, mentioned, or either);
  - mood range;
  - tracker condition;
  - place;
  - context;
  - kind (entry or check-in);
  - dates.
- Results come back fast on a phone with 20,000 entries: well under 100 ms per query.
- Two screens share one filter model and one query:
  - **Screen A**, the main one: a search box, filter chips and the results.
  - **Screen B**, "More filters": every filter at once and a live "Show N entries" button.

## Non-goals

- **The Nano plain-language layer** (a question translated into this filter). It is a later issue, built on top of this filter model.
- **Semantic or embedding search.** Decide after living with keyword search.
- **Matching inside words** (`ning` finding `running`). FTS5 trigram would need Room 3 or a hand-maintained index.
- **Saved searches and search history.**
- **Searching people pages** (notes, likes, gift ideas). The search covers entries only.

## Anti-goals

- **A search that misses what the timeline shows**, for example an entry saved a moment ago, or an imported one. The index must never drift from the entries.
- **Anything that reads as an insight or a cause.** Results are a list of entries, with no counts by mood or "you tend to…". Copy never says "causes" or "makes you".
- **Search text or results in logs.**

## Constraints

- Room 2.8.4 (KMP), SQLCipher on Android and the bundled SQLite on JVM and iOS. Measured on the S10: sqlcipher-android 4.21.0 supports FTS3, FTS4 and FTS5. The bundled driver must be checked in step one.
- The database is at version 1 with no destructive fallback. A new index means a real 1 → 2 migration, a committed `2.json`, and a migration test, with `room-testing` added back.
- Repositories return `DataResult` and rethrow `CancellationException`. Today comes from `AppClock`.
- Keep each PR under ~100 files.

## Approaches

| | How | Trade-off |
|---|---|---|
| **FTS4 index (chosen)** | Room `@Fts4` on the entry text with `contentEntity = EntryEntity` (external content: the text is stored once, and Room's triggers keep the index in step on every insert, update and delete). Tokenizer `unicode61` with `remove_diacritics=2`. Text query: `MATCH`; filters: plain SQL joins. | Measured: builds in 280 ms for 20,000 entries; a query takes about 1 ms. Needs the 1 → 2 migration. Prefix matching only. |
| `LIKE '%word%'` | No index; a scan. | No migration, and it matches inside words. But it took 110 to 145 ms at 20,000 entries, it folds case only for ASCII (so `é` ≠ `É`), and it doesn't fold accents. |
| FTS5 trigram | Matches inside words. | Room 2.8 has no `@Fts5`. It needs Room 3 or an index kept in sync by hand. |

The owner chose the FTS4 plan in #39.

## Design

### Index (PR 1)

- **Entity:** `EntryFtsEntity` (`@Fts4(contentEntity = EntryEntity::class, tokenizer = "unicode61", tokenizerArgs = ["remove_diacritics=2"])`), table `entries_fts`, column `text`. The `rowid` is the entry id.
- **Migration 1 → 2:**
  - It creates the table with the exact `CREATE VIRTUAL TABLE` from `2.json`. Room's generated `onPostMigrate` creates the `room_fts_content_sync_*` triggers itself; check this in the migration test.
  - It also adds `Index("occurred_at")` on `entries`, because results sort on it and filter-only searches would otherwise scan.
  - It ends with `INSERT INTO entries_fts(entries_fts) VALUES('rebuild')`, so every existing entry is indexed in one go.
- **Tests:**
  - The first test is on JVM: the bundled driver accepts `fts4` with `unicode61 remove_diacritics=2`.
  - `MigrationTestHelper` on JVM (`room-testing` added back; schema directory, a file path, `BundledSQLiteDriver`, `LatticeDatabase::class`): open version 1 with rows, migrate, and check that `MATCH` finds them. The migration is registered once, in `configureLatticeDatabase()`.
  - `EncryptedDatabaseTest` gains a SQLCipher case on the device.
- **Export and import need no change.** The index is derived and not exported. `replaceAll` deletes and inserts through the entries table, so the triggers keep the index right. `BACKUP_FORMAT_VERSION` stays 1.

### Filter model (PR 1, `core/data/.../search`)

```kotlin
data class SearchFilter(
    val text: String = "",
    val people: List<PersonFilter> = emptyList(),   // each must hold (AND)
    val mood: MoodRange? = null,                    // faces, from..to; on each entry's own valence
    val trackers: List<TrackerCondition> = emptyList(), // each must hold (AND)
    val places: Set<String> = emptySet(),           // any of them (OR): "at home or at work"
    val contexts: Set<String> = emptySet(),         // all of them (AND)
    val kind: EntryKind? = null,
    val dates: DateRange? = null,                   // inclusive local dates; presets resolve through AppClock
)
data class PersonFilter(val personId: Long, val how: How) { enum class How { WITH, MENTIONED, EITHER } }
data class TrackerCondition(val trackerId: Long, val test: Test)
// Test: Had / DidNotHave (toggle), AtLeast(n) / Below(n) (count and value)
```

- **Mood bounds.** Valence is stored as a free value (`Mood.fromGrid`), not as one of five. A `MoodRange` of faces therefore turns into valence bounds that agree with `Face.nearest`. Ties go to the lower face, so -0.75 counts as AWFUL. One function holds this, and a test pins every boundary. An entry with no mood never matches a mood filter. Energy is not filtered, for now.
- **Tracker conditions are judged per day.** Each one is a `local_date IN (SELECT ... FROM tracker_events JOIN entries ... GROUP BY local_date HAVING ...)` subquery.
  - A count or value tracker uses the day's total, as "Today so far" does.
  - A day with nothing logged satisfies `DidNotHave` but no numeric test.
  - Sleep is compared on the same `local_date`. It is logged on the morning after the night, so that day is the one it belongs to.

- **The text query:**
  - Typed text becomes a safe `MATCH` string: words are split on whitespace.
  - Each word becomes `"word*"`: quoted, with the `*` inside the quotes, which is FTS4's prefix form. FTS5's `"word"*` is not a prefix in FTS4. FTS4 has no escape inside quotes, so a `"` or `*` within a word becomes a space; the tokenizer splits there anyway. A `"quoted phrase"` stays a phrase.
  - All words must match. FTS operators typed by the user (`OR`, `NEAR`, `-`) are plain words.
- **One query, two shapes:**
  - `search(filter, limit, offset)` returns rows ordered newest first (`occurred_at DESC, id DESC`).
  - `count(filter)` returns the count for "Show N entries".
  - Both are `@RawQuery` DAO methods taking a `RoomRawQuery` (common code; `SupportSQLiteQuery` is Android-only). One builder makes both, with values bound in `onBindStatement` and never written into the SQL.
- **Highlighting is done in Kotlin**, in common code. It takes no `snippet()` dependency, and filter-only results show no highlight.
  - **Splitting words:** it splits words the way `unicode61` does, so letters and digits are word characters and everything else, `_` included, separates words. `~coffee_shop` is indexed, and highlighted, as `coffee` and `shop`.
  - **Folding accents:** common code has no `Normalizer`, so a small hand-written table folds the Latin letters with accents (À–ž and the common extras).
  - **Marking:** it marks the word prefixes in the shown text.
  - **Excerpt:** it also returns a short window of text around the first hit, because a match below the timeline's four lines would otherwise be hidden.
- **Text search also finds `@handle` and `~place` words**, because they are part of the indexed text. That is intended.

### Screen A (PR 2, `features/journal/.../search`)

- **Entry point:** a search icon in the Journal top bar opens `SearchDestination`.
- **Layout:** a search box at the top, a chip row under it, then the results.
  - Each active filter shows as a chip with a ×.
  - The chip row ends with "+ Filter" (quick pickers for person, mood, place, kind and dates) and "More filters" (screen B).
- **Typing `@name`** offers the matching people. Picking one turns it into a person chip with "either".
- **Results:**
  - A row is like the timeline's, and is shared from it (`ItemRow` is private today). It shows the date as well as the time, since there are no day headers. The text is the excerpt around the first hit, with the matched words highlighted.
  - Newest first, 50 at a time as you scroll (plain limit and offset; there is no paging library).
  - A tap opens the entry.
  - The query runs again when the screen comes back to the front, so an entry saved or deleted meanwhile shows up. There is no live stream.
- **States:**
  - An empty box with no filters shows nothing yet ("Search your journal").
  - No matches shows "No entries match".
- **Saved state:** the filter is kept in `SavedStateHandle`, so it survives rotation and process death. The query re-runs on every change, debounced by 200 ms while typing.

### Screen B, "More filters" (PR 3)

- **Every filter at once:**
  - People, with a with / mentioned / either toggle.
  - A mood range of two face pickers.
  - Tracker conditions: pick a tracker, then a test that fits its kind.
  - Places and contexts as chips taken from the tokens actually used.
  - Kind.
  - Date presets (last 7 days, last 30 days, this year) and a custom range.
- **"Show N entries"** updates live (`count`) and returns to A. The filters set in B appear there as chips.

## Decided: tracker conditions are per day

The owner chose per day. "Sleep under 6 h" matches every entry on a day whose sleep events total under 6 h, including an evening entry when sleep was logged in the morning check-in. This matches how the check-in already shows "Today so far". A toggle means "had it that day".

**Later, Health Connect.** The Health Connect phase reads health data beside the journal and matches it by day (main design, Daylio design: it doesn't write into trackers).

- **When it arrives,** it adds its own day-level conditions to `SearchFilter`, such as `HealthCondition(SLEEP, Below(6 h))`.
- **The Sleep tracker condition stays** for the days logged by hand, including the imported years.
- **Because both are day-level,** they combine the same way, and nothing here needs to change for it.

## My calls, open to correction

- The search icon goes in the Journal top bar, not a new tab.
- Places match any of them (OR), and contexts match all of them (AND).
- Mood is judged on each entry's own mood, not a day's average. "Low-mood days after little sleep" gives the low-mood entries on short-sleep days. Averages by day belong to Insights.
- No energy filter for now.
- An entry with no mood never matches a mood filter.
- Results load 50 at a time.
- Typing waits 200 ms before searching.
- Accented and unaccented letters match each other (`cafe` finds `café`).

## Left to the builder

- Composable structure.
- The exact query SQL. It must use bound arguments, and `EXPLAIN QUERY PLAN` must not scan `entries` when only text is given.
- Pickers' look, following `LatticeTheme`.
- Test fixtures, which are invented.

## PRs

1. **Data:** the FTS4 entity and migration, `2.json`, the migration tests, `SearchFilter`, the query and count, highlighting, and the repository (`SearchRepository`, Koin).
2. **Screen A:** search, chips, results, and the entry point.
3. **Screen B:** More filters.
