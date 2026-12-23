# Entry read view and editor redesign

Status: designed with the owner on 2026-12-22; layout approved from the clickable mockup (`docs/superpowers/mockups/entry-redesign.html`: open it in a browser). Milestone v0.4.0, part of #129. Folds in and closes #145 (energy is saved but never shown): energy shows on the read view; the timeline row stays light, with no energy chip (owner's choice). Owner's words in quotes. Calls marked *(my call)* were proposed by the designer and not contested; check them while reading.

## Intent

These two screens were built before the v0.4.0 redesign and before the shared `core/ui` pieces existed, so they look like a different app from the person page, the timeline and the check-in. The owner doesn't use the app daily yet, so this isn't designed around a usage pattern. The goal is that both screens are built from the same pieces and read the same way as the redesigned screens.

What's wrong today:
- **Read view:**
  - It shows raw tokens (`@sam`, `#coffee(2)`, `~the_market`), while the timeline row shows "Sam Lee", "coffee 2", "the market". The owner: "the read-view should show the tokens the same way the timeline does".
  - Its tracker chips are disabled `AssistChip`s, which look greyed out and broken: "we need to fix those chips".
  - Energy is never shown anywhere (#145).
- **Editor:**
  - Save sits at the bottom of a scrolling column, out of reach (the same problem the old check-in had).
  - The layout is an ad-hoc column with literal dp spacing.

## Which screens this covers

There are three screens around an entry. This design covers two:

| Screen | Opened by | In this design |
|---|---|---|
| Check-in | a face on the timeline; the shortcut | No. Redesigned in #159. |
| Entry editor | the composer's ↗ (new long entry); ✎ on a long entry's read view (edit) | **Yes** |
| Read view | a row on the timeline, search, a person's page | **Yes** |

**The editor is one screen, empty or filled in.** A new entry and an edited entry use the same screen, as today. The owner's model: the screen that creates a thing is the screen that edits it, pre-filled.

**Editing a check-in is not in this design.** Today ✎ on a check-in opens the entry editor in a cut-down check-in mode, where trackers and people can't change. The owner decided check-ins should be editable ("ofc they should become editable"). That's #162: editing a check-in opens the check-in screen itself, pre-filled, and it needs a data-layer change. **Until #162 lands, the editor's check-in mode stays exactly as it is today**, behaviour and look. The builder of this design must not change or remove it. #162 removes it.

## Goals

### Read view

The mockup's "Read view" tabs show it. Top to bottom:

1. **Top bar** (`SubPageScaffold`):
   - Back.
   - The title is the entry's day part, worded as the save moment says it: `loggedWhen(local time, today)` from core/ui (`text/DayPart.kt`), e.g. "Saturday evening" or "Dec 4 evening". *(My call: the old title, "Entry" or "Check-in", moves into the header card.)*
   - Actions as today: "Find details" (a text button, shown only while suggestions are on; enabled only when Nano is ready, no search runs and the entry is loaded) and ✎ Edit (content description "Edit").
2. **Header card** (`SectionCard` with no title):
   - **With a mood:** the face (`Face.nearest(valence).emoji()`, large, in a circle ringed in its mood colour from `LocalMoodColors`), then on the right a first line holding the mood word, followed by energy when there is one ("Good · High energy"), and a muted second line with the kind and the exact date and time ("Check-in · Sat 19 Dec, 19:40" or "Entry · Fri 18 Dec, 22:10").
     - The mood word is `Face.label()` (core/ui). Energy is `EnergyStep.nearest(energy)`, worded "Low energy", "OK energy" or "High energy" (new strings).
     - One rule for check-ins and grid entries alike: a grid entry shows the face and energy word, not the grid's corner word ("Relaxed"). *(My call.)*
   - **With no mood** (a long entry may have none): no face. The kind and date line, then a muted "No mood set".
   - **TalkBack:** the card reads as one item, e.g. "Good, high energy. Check-in, Saturday 19 December, 19:40".
3. **The text**, leading the page, in `bodyLarge`:
   - **Rendered as the timeline renders it:** core/data `tokens/renderTokens(text, names)`. A handle shows as its person's name, other tokens show without their symbol and with `_` as a space, and `#coffee(2)` shows as "coffee 2". The token colours are the timeline's own (`EntryRow`'s `styled`). Names come from `JournalRepository.handleNames()`, as the timeline gets them.
   - **Sentences are kept:** the text is still split into sentences exactly as Find details splits it (`EntryUiState.sentences`, so indices match), and each sentence is rendered on its own.
   - **Long-press a sentence** to select it (tag `sentence-$i`, long-click label "Select"). A selected sentence gets the `secondaryContainer` background, and a tap moves or clears the selection, as today.
   - **The bottom bar** offers Cancel and "Save to…" while a sentence is selected, as today.
   - **"Save to…" works as today, but starts from the rendered sentence** ("Sam Lee" rather than "@sam"). The sheet's text is editable as before. *(My call.)*
4. **Tapped trackers** as pills: core/ui `TagChip`, the same pills and the same rule as the timeline row. Only events with `source == EventSource.TAP` get a pill, worded "😴 sleep 7.5" (emoji, the tag with `_` as a space, then the value).
   - A tracker, place or context written in the text already shows in the text, so it gets no pill.
   - No row at all when nothing was tapped.
   - This replaces the disabled `AssistChip`s.
5. **People card** (`SectionCard` titled "People"), shown only when the entry has someone:
   - One row per person: the core/ui `InitialsFace`, then the name, then a muted note on the right.
   - The note is "with" plus the contact mode when one was given ("with · in person", "with · call", "with · messages"), "with" alone when none was, or "mentioned".
   - **The mode needs one new read** (owner's choice). Check-ins write `entry_contacts.mode`, but nothing reads it back today: `TimelineItem.withPeople` is `PersonRef` (id and name), and `EntryWithRelations` reaches people through a junction that drops `mode`. Add a DAO query for one entry's contacts with their modes, and a repository read (`JournalRepository.contactModes(entryId): Flow<Map<Long, ContactMode?>>` or similar, a plain `Flow` like the other observed reads). Only the read view uses it; `TimelineItem`, the timeline, search and the person page don't change.
   - "With" people come first, then mentioned people not already listed. Someone both with and mentioned is listed once, as "with".
   - A tap on a row opens their page (as today's chips do).
   - Tags: `person-with-$id` and `person-mentioned-$id`, as today.
6. **The Find details card** (`SuggestionCard`) as today: its states, Save, dismiss and Try again are unchanged. It sits after the People card. *(My call: it was above the text; the text now leads.)*
   - **No raw tokens in suggestions** *(my call)*: the model reads the raw sentences and can echo a token into a suggestion ("likes #coffee at ~the_market"). `EntryViewModel` passes each suggestion's text through `renderTokens(text, names)` before the card shows it, so the card's row, its edit field and the saved detail all hold the rendered text. Grounding and the prompt don't change.
7. **Photos:** the 3-column `PhotoGrid` as today; a tap opens the viewer at that photo.
8. **Unchanged:** the snackbar messages, and leaving when the entry is gone (only once resumed, as today).

### Entry editor (long entries)

The mockup's "Editor" tabs show it.

1. **Header row** (no title text, *my call*: like the check-in's header; the old titles "New entry" and "Edit entry" go away):
   - **Close** at the left, a text button. With unsaved changes it asks "Discard changes?" as Back does today (the same `ConfirmDialog` wording). With none, it leaves.
   - **Date and time** at the right, as two tappable chips ("Fri 18 Dec" and "22:10", formatted with `formatDate` and `formatTime`). They open today's Material date picker and 24-hour time picker. Both are disabled while a save runs, while a restored save is being checked, and once saved; a picker left open closes, as today.
   - **⋮** only when editing an existing entry, holding **Delete**, which asks "Delete this entry?" / "This can't be undone." (`ConfirmDialog`, as today).
   - System Back behaves exactly like Close.
2. **The text box**, first and large, filling the width:
   - The same field as today: `TextFieldState`, the draft-cap input transformation (`editorTextCap`), the echo guard (`SentText`), token highlighting as the output transformation, read-only while saving or settling, and tag `entry-text`.
   - The placeholder is "Write something…" (today's `timeline_write`), with today's token hint line under it.
   - **`@` suggestions:** typing `@` and a prefix offers matching people under the field, through core/ui's shared `atWord`, `peopleMatching` and `PersonSuggestionRows` (as the composer and search use them). A pick replaces the `@word` with `@handle ` and moves the cursor after it. Archived people are offered after live ones, as `peopleMatching` orders them. This is new for the editor; the owner approved it in the sketch.
   - **"Shows as:" preview** *(my call)*: when the text holds at least one token, a muted line under the field shows the text as rows will show it (`renderTokens`, same colours). It's display only.
3. **"Mood · optional" card** (`SectionCard` with the title and a Clear text button in the title row, disabled when no mood is set) holding today's `MoodGrid` unchanged (corners Excited, Tense, Down, Relaxed; tap or drag; its TalkBack description).
4. **"Photos" card** (`SectionCard`) holding today's `PhotoRow` (add, remove, the adding and restoring state, disabled while a save runs).
5. **Error line** above Save when the last save failed or a restored save can't be checked (as the check-in now does: on every state of the screen, never hidden in a scrolled area).
6. **Save, pinned** at the bottom (outside the scrolling area, like the check-in's): full width, at least 56 dp tall, enabled by today's `canSave`. A tap clears focus and hides the keyboard first, as today.
7. **After Save,** everything as today:
   - Unknown `@handles` raise the shared `UnknownHandlesSheet` ("Add people?").
   - A new entry plays the save moment (`MomentOverlay`), with the editor out of TalkBack's reach under it, then lands on its read view with suggestions requested (`onEditorSaved(id, wasNew = true)`).
   - An edit returns to the read view and asks it to suggest again (`onEditorSaved(id, wasNew = false)`).
   - Delete leaves both the editor and that entry's read view in one step (`onEditorDeleted`).
8. **The composer hand-off is kept:** `EntryEditorDestination(text, face)` seeds a new entry once (`editor_seeded`), and a restored draft wins.

**Rule: every action the old screens offered stays reachable.** The inventory below places each one.

## Inventory: what the screens do today, and where each goes

### Read view (`entry/read/EntryScreen.kt`, `EntryViewModel`)

| Today | In the redesign |
|---|---|
| Title "Entry" / "Check-in" | Title becomes the day part; the kind moves to the header card's date line |
| ✎ Edit (`edit`), enabled once loaded | Kept in the top bar |
| "Find details" (`find-details`), shown while suggestions are on, enabled when ready | Kept in the top bar, same rules |
| Face + "Fri 4 Dec 2026 · 09:05" | Header card (face, mood word, energy, kind, date and time) |
| Tracker chips (all events, disabled `AssistChip`) | Tapped trackers only, as `TagChip` (the timeline's rule) |
| "With" and "Mentioned" chip rows, tap → person page | People card; tap → person page; same tags |
| Suggestion card and all its actions | Kept, after the People card |
| Sentences with raw tokens, long-press to select, tap to move or clear | Kept, rendered like the timeline |
| Bottom bar Cancel / "Save to…", the sheet, the sheet counter and `sheetClosesAfterSave`, saves in flight | Kept unchanged |
| Photo grid, tap → viewer at index | Kept |
| Snackbar messages | Kept |
| Leaves when the entry is gone, only once resumed | Kept |
| Suggestions stop on pause and resume on resume; `suggest` route flag; `suggestAgain` after an edit | Kept unchanged (view model) |

### Editor (`entry/EntryEditorScreen.kt`, `EntryEditorViewModel`)

| Today | In the redesign |
|---|---|
| Titles "New entry" / "Edit entry" / "Edit check-in" | Long entries: no title (my call). Check-in mode: unchanged until #162 |
| Back with unsaved changes → "Discard changes?" | Close and system Back, same dialog |
| Delete (top bar, existing entries) → confirm | In ⋮, same confirm |
| Date and time buttons (`entry-date`, `entry-time`), pickers (`entry-date-picker`), locked while saving | Header chips, same tags, same pickers and locking |
| Text field: draft cap, echo guard, highlighting, hint, read-only while saving | Kept; plus `@` suggestions and the "Shows as" preview |
| Mood (optional) + Clear + `MoodGrid` (long entries) | "Mood · optional" card |
| Check-in mode: faces, energy chips, display-only trackers, "With …" line | Unchanged until #162 removes it |
| `PhotoRow`, picked photos via `ReceivePickedPhotos` | Photos card; picking unchanged |
| Error text | Error line above the pinned Save |
| Save at the bottom of the scroll | Pinned Save |
| Unknown-handle sheet, save moment, post-save navigation, delete navigation | Unchanged |
| Saved state: `editor_draft`, `editor_seeded`, `editor_saving` | Unchanged |

## Non-goals and anti-goals

- **No change to the editor's check-in mode** (see above); no check-in editing of trackers or people here (#162).
- **No schema or backup change:** the database schema and the backup format stay as they are. `core/data` gains only the contact-mode read above. The other new reads already exist: `handleNames()` in the read view and the people list for `@` suggestions in the editor.
- **No new token kinds, no token editing on the read view, no Markdown** (#40 stays separate).
- **No drawn faces:** faces stay emoji until #132.
- **Rules kept:** a mention is never contact (the People card's "mentioned" never implies "with"); copy never says "causes" or "makes you"; no literal colours.
- **Anti-goal:** the read view must never show a raw token to the reader. Everything it shows goes through `renderTokens`, as the timeline does: no `@`, `#`, `~` or `+` symbol and no `(value)` suffix; `_` becomes a space for trackers, places and contexts. A handle with no matching person shows as `renderTokens` shows it (the handle's text without `@`, underscores kept, like the timeline) *(my call: matching the timeline exactly, rather than changing `renderTokens` in core/data, which would also change timeline and search rows)*. The editor's field is the only place the raw form appears, on purpose.

## Constraints

- **Build from core/ui:** `SubPageScaffold`, `SectionCard`, `TagChip`, `InitialsFace`, `ConfirmDialog`, the `@`-suggestion pieces, `Spacing`, `LocalMoodColors`, `LatticeIcons` (⋮ is `LatticeIcons.More`, content description "More options").
- **A piece two screens need moves to core/ui.** The timeline's token styling (`EntryRow`'s private `styled`) is now needed by the read view and the editor preview. Move it to a shared place, `features/journal` or core/ui, wherever the token colours already live, rather than copying it.
- **Screen text in compose resources;** counts use `<plurals>`; dates and times formatted in code.
- **TalkBack:** the header card is one item; the People rows are buttons that read the name and the note; a selected sentence still announces the long-click label "Select".
- **Motion:** none new, beyond what the save moment already does.
- **Tests:** today's `EntryContentTest`, `EntryEditorFieldTest`, `EntryEditorPhotosTest`, `EntryEditorViewModelTest` and the suggestion tests keep passing, retargeted to new tags where needed. New tests cover:
  - the read view never shows a raw token (a handle shows as the name, `#coffee(2)` as "coffee 2");
  - energy shows in the header ("High energy"), and an entry with no mood shows "No mood set";
  - only tapped trackers become pills;
  - the People card (with and mode, mentioned, someone both is listed once, a tap opens them);
  - the contact-mode read (a repository test: a check-in with modes and without, an entry with none);
  - "Save to…" starts from the rendered sentence;
  - the editor's Close with and without changes, ⋮ → Delete → confirm, `@` suggestions replacing the word, Save pinned and reachable with a long text;
  - the check-in mode still renders as before.

## Approaches considered

- **Chosen: rework both screens in place,** as the check-in redesign did. `EntryViewModel` and `EntryEditorViewModel` stay: the draft and save-marker machinery, photo staging, Find details, "Save to…" and the unknown-handle sheet are already tested.
- **New screens:** would throw away that tested machinery for no gain.
- **One shared "entry form" for the check-in and the editor:** the two ask different things (a face gate and tiles versus free text with an optional mood), so a shared form would be a compromise for both. Rejected.

## Build order and shared pieces

- **After #159 merges** *(my call)*. The editor borrows the check-in's header (Close as a text button, date and time on the right), its pinned Save bar and its error line above Save. Build this on main once #159 is in, not stacked on it.
- **Those three pieces move to core/ui** in the editor's PR *(my call, per CLAUDE.md: a piece a second screen needs moves to core/ui)*, and the check-in switches to them in the same PR, its tests retargeted. Suggested names: a form header (Close plus a trailing slot) and a pinned action bar (an optional error line plus the button). The token styling (above) moves the same way.
- **Two PRs** fit the ~100-file limit comfortably and keep review small: (1) the read view, with the shared token styling and the contact-mode read; (2) the editor, with the shared header and Save bar and the check-in's switch to them.

## Left to the builder

- Sizes within `Spacing`; the face size in the header card (the save moment's is the largest; this one should be smaller).
- The exact TalkBack sentence for the header card's date (spoken date wording).
- Where the shared token styling lives (see Constraints).
- How the `@` suggestions sit under the field (a column under it, as the composer does, is fine).
- Tags for new pieces (keep the old tags listed above).
- Two behaviours the inventory covers under "unchanged" but doesn't name: the editor leaves when its entry is gone (`notFound` → `onDone`), and the check-in mode's text label stays "Note".
