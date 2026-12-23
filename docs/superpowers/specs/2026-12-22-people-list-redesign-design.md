# People list redesign

Status: designed with the owner on 2026-12-22; layout approved from the clickable mockup (`docs/superpowers/mockups/people-list-redesign.html`: open it in a browser). Milestone v0.4.0, part of #129. Calls marked *(my call)* were proposed by the designer and not contested; check them while reading.

## Intent

The People tab was built before the v0.4.0 redesign and the shared `core/ui` pieces. Each row is three lines of plain text (name, "@handle", "last with: Fri 4 Dec 2026") with a divider, so it reads as a text dump next to the redesigned person page. The goal is that the list is built from the same pieces as the person page (the initials face, the relative "last with" wording) and becomes quicker to scan and search as people are added.

The owner doesn't use the app daily yet, so this isn't designed around a usage pattern.

## Goals

The mockup shows it, with three states: something due today, nothing due, and no people yet.

1. **Top bar:** the title "People" and, at the right, the existing **Today** text button with its count badge when something is due (tag `people-today`, as today).
   - It stays even when nothing is due, so snoozed items stay reachable and can be unsnoozed (today's rule).
2. **Search field** *(my call)*, first in the list:
   - Placeholder "Search people". A clear (✕) button appears while it holds text, content description "Clear search".
   - It matches by the same rule as the check-in's and composer's suggestions: a handle, or any word of the name, starting with the text, case ignored. A leading `@` is ignored, so "@sam" and "sam" match alike. `peopleMatching` itself can't be called as is (it caps at 5 and reorders archived people last, as suggestions need), so its match test moves into a small shared core/ui function that both `peopleMatching` and the list use *(my call)*; the list keeps its own order.
   - **Several words** *(my call)*: the text is trimmed and split on spaces, and each word must prefix-match the handle or some word of the name, so "Sam Lee", "lee sam" and "sam " all find Sam Lee. Suggestions never pass a space (`atWord` stops at one), so `peopleMatching` behaves exactly as before.
   - **"Holds text"** means at least one word remains after trimming and dropping a leading `@`. Blank text or a bare "@" counts as empty: the list is unfiltered, the Today card shows, the fold keeps its own state, and "No one matches." never appears.
   - It narrows the list in place, together with the label filter (both apply).
   - While it holds text, matching archived people are shown too *(my call)*: under a plain heading "Archived (N)" in place of the fold button, not tappable, with N counting the archived people that match (search and label). The fold's own open or closed state isn't touched, so clearing the text shows the fold exactly as it was. No archived match: no heading.
   - The text lives in a `SavedStateHandle` (`people_search`), so it survives a process death. `PeopleListViewModel` has none today; it gains one as a constructor parameter (Koin's `viewModelOf` supplies it).
3. **Label filters,** as today: "All" plus one chip per label, shown only when labels exist (tags `filter-all`, `filter-$id`). A filter on a deleted label falls back to All (today's rule).
4. **Today card** *(my call)*, shown only when something is due **and the search field is empty**:
   - It's a `SectionCard` that's one tap target (`onClick` opens Today, as the top-bar button does).
   - Inside: "Today · N reminders" (a plural), then one muted, single-line, ellipsized summary of the due items in their plan order, joined with " · ". A date item reads "🎂 {label} · {name}, {when}", with `when` "today" or "in N days" (new card strings without the parentheses the person page's `date_today` and `date_in_days` use), a 🎂 for a birthday and 📅 for other dates. A stay-in-touch item reads "☎ Stay in touch · {name}".
   - The data is the `TodayPlan` the screen already reads through `TodayViewModel` for the badge; nothing new is read.
   - TalkBack reads the card as one button: "Today, N reminders: …", then the summary.
5. **Rows,** for active people sorted by last contact (today's order):
   - The core/ui `InitialsFace` (with the person's id as its seed, as the person page uses it), about 40 dp. This is the slot #128's photo fills later.
   - The name (`titleMedium`), with "@handle" under it, muted.
   - At the right, "last with" in the person page's words (`formatLastWith`: "Today", "Yesterday", "3 days ago", "2 weeks ago", "2 months ago", a date after a year, "Never"), muted.
   - No dividers: spacing separates the rows. A tap anywhere on the row opens the person.
   - TalkBack reads each row as one button: "{name}, @{handle}, last with {when}".
6. **Archived fold,** as today: core/ui `FoldButton` reading "Archived (N)", closed by default, opening the archived rows (same row look; they may be slightly muted).
7. **Add person,** as today: the extended FAB "Add person" opens `PersonEditDialog` unchanged. The handle is suggested from the name until edited (`suggestHandle`), errors are shown in place, and a taken handle is refused. A successful add closes the dialog and stays on the list (today's behaviour).
8. **Empty states,** through `EmptyState`, checked in this order:
   - No people at all: "No people yet. Add someone to keep track of when you last saw them." The search field and the label chips are hidden then *(my call: nothing to search or filter)*. "No people at all" ignores the filters: the view model reads the unfiltered list's emptiness (`people.people(null)`, a second observed read in the view model, no data-layer change), so a restored search text or a label filter can never hide every row and the controls that would clear them.
   - No search, a label with no one: "No one has this label yet."
   - A search with no match (whatever the label filter): "No one matches." *(my call)*.
9. **Unchanged:** the Today count is refreshed on resume (`todayViewModel.refreshDay()`), and the list keeps room at the bottom so the FAB never hides the last row.

**Rule: every action the old screen offered stays reachable.** The inventory below places each one.

## Inventory: what the screen does today, and where each goes

| Today | In the redesign |
|---|---|
| "Today" top-bar text button with count badge (`people-today`), always shown | Kept |
| Today count refreshed on resume | Kept |
| Label filter chips: All + each label (`filter-all`, `filter-$id`), only when labels exist; a deleted label falls back to All | Kept, but hidden when no person exists at all (today they show on the empty screen) |
| Active people sorted by last contact; rows: name, "@handle", "last with: {date}" or "no check-ins with them yet", divider | Rows rebuilt: initials face, name over handle, relative "last with" at the right, no divider |
| Row tap → person page | Kept |
| Archived fold "Archived (N)" (`FoldButton`), closed by default | Kept; also opens while searching |
| "Add person" extended FAB → `PersonEditDialog` (name, handle suggestion, errors, taken handle) | Kept unchanged |
| Empty states: no people; no one with the label | Kept; plus "No one matches." for a search |
| Bottom padding for the FAB | Kept |

New: the search field, the Today card.

## Non-goals and anti-goals

- **No photos yet:** #128 adds a person's photo (schema, storage, backup). This design only uses `InitialsFace` in the slot the photo fills later; #128's builder swaps it.
- **No labels on rows:** `PersonSummary` doesn't carry labels, so showing them would need a new read. The filter chips cover it *(my call)*.
- **No new sort orders,** no alphabetical index, no grouping by label.
- **No data changes:** nothing changes in `core/data`, the schema or the backup.
- **The Today screen isn't redesigned here.** It's its own design later in #129.
- **Rules kept:** "last with" counts only "with" days, never mentions (a mention is never contact); no literal colours.

## Constraints

- **Build from core/ui:** `InitialsFace`, `SectionCard`, `FoldButton`, `EmptyState`, `Spacing`, `LatticeIcons` (the search icon: use `LatticeIcons.Search`, which search already uses; ✕ is the existing close icon). The search field may reuse what the journal search screen uses, but it needn't: a plain `OutlinedTextField` with a leading icon is fine.
- **`formatLastWith` is today in `features/people`** (`LastWith.kt`) and stays there: both the person page and the list are in `features/people`.
- **Screen text in compose resources;** "N reminders" is a `<plurals>`.
- **Emoji go on in code, not in strings:** `LatticeIconsTest.noControlIsAGlyph` fails on a string resource that starts with a short symbol and a space, so the card's 🎂, 📅 and ☎ are prefixed in code and the strings hold only words ("{label} · {name}, {when}", "Stay in touch · {name}"). The mockup's 🔔 and › on the card are left to the builder (an icon from `LatticeIcons` or nothing).
- **Tests:** today's `LabelFiltersTest`, `PeopleListViewModelTest`, `TodayActionTest` and `LastWithTest` keep passing, retargeted where needed. New tests cover:
  - search narrowing by name word and by handle, with and without `@`, combined with a label filter;
  - the archived fold opening while searching and returning to its state after;
  - "No one matches.";
  - the Today card shown only when items are due and the search is empty, its count and summary line, a tap opening Today;
  - a row's TalkBack text and tap;
  - the search text surviving a recreated view model (`SavedStateHandle`).

## Approaches considered

- **Chosen: rework `PeopleListScreen` in place.** `PeopleListViewModel` gains the search text (combined with the label filter in its flow), and the screen reuses the `TodayViewModel` it already holds for the badge to fill the card.
- **A new screen:** would duplicate the label filter, the add-person flow and their tests. Rejected.
- **Search behind an icon** (as the timeline does): one more tap for the main thing a growing list needs. A field at the top is simpler *(my call)*.

## Left to the builder

- Sizes within `Spacing`; the face size (about 40 dp).
- Whether the search field scrolls with the list or stays pinned under the top bar (scrolling with it is fine).
- How the summary line is cut when long (ellipsize at one line).
- Tags for new pieces (keep the old tags listed above).
