# One kind of entry (#180)

## Why

A check-in and an entry have grown into the same thing seen through two screens. The check-in has trackers, people and energy but no `@` suggestions; the editor has the writing help but no trackers or people, and its own mood grid. What you logged first decides what you can add later. The two screens also each carry their own copy of the code that keeps your writing safe, and the copies have drifted.

The owner approved the direction on 2026-12-24 and the clickable mockup ("One kind of entry") on 2026-12-25.

## Goals

- **One form** for everything: any of a mood, energy, trackers, "with" people, text and photos, all optional. It saves once at least one of them is there (energy needs a mood).
- **Two ways in, in a different order.** From a face, everything shows: mood, trackers, people, text, photos. From writing (the composer's ↗, or "Write instead" on the faceless page), text comes first, then mood and photos, with trackers and people behind one "Trackers and people" button.
- **An edit** opens writing first only if the entry has text and no trackers or people; otherwise everything shows. The button is open already if there is something behind it.
- **Five faces everywhere**, with three energy buttons in the mood card once a face is picked. A second tap on the chosen face clears it, and its energy. The editor's mood grid goes.
- **`@` suggestions, "Shows as" and the new-people prompt** for text in either order.
- **Words:** everything saved is an "entry". "Check in" names only the quick action (the shortcut, the reminder, Today's button).
- Search loses its Kind filter.

## Non-goals

- How the composer, the read view and the timeline look or behave (the read view's title drops the word "Check-in" or "Entry" and shows the date and time).
- Suggestions from Nano, and anything in Insights beyond checking that nothing counts by kind (nothing does).

## Anti-goals (a failure even if it works)

- An older entry's exact mood moves to a face's value because someone fixed a typo.
- `@name` in text becomes contact. Only a tap under "Who were you with?" does.
- A backup made before this no longer opens.
- An interrupted save adds a second entry.

## What to do with the `kind` column

`entries.kind` says `checkin` or `entry`. After this nothing asks it. Three ways to treat it:

1. **Leave the column, stop reading it (chosen).** Every save writes `entry`; rows already there keep their value until they are next edited. No migration, and the backup format stays 2, so a backup from the new version still opens in v0.4.0.
2. **Drop it now.** Cleaner to read. But SQLite makes us rebuild the `entries` table, which every other table and the search index hang off, in an encrypted journal, only to remove a word nobody sees. The backup format would go to 3.
3. **Keep it as "how it was made".** That invents a meaning nothing needs, and an entry changed from the other side would say the wrong thing.

The column goes with the next change that has to rebuild `entries` anyway. `EntryKind` gets a comment saying that.

What follows from (1):
- `BackupCodec` still accepts and writes `kind`, and still refuses a `checkin` without a mood. No such row can exist: a check-in that loses its mood is an edit, and an edit writes `entry`. So no backup holds one, and v0.4.0, which refuses it too, never meets one.
- `JournalRepository` gets one draft and one call: `EntryDraft` holds the mood, taps, people, text, time and photos, and `saveEntry(id, draft)` also replaces `saveCheckIn` and `updateCheckIn`. A part left null is kept on an update. `InputProblem.CHECKIN_NEEDS_MOOD` goes.
- `findSaved` no longer asks for a kind.
- The save moment counts "entries this week", every kind together.
- A saved search or a restored search screen that still names a kind decodes, and the kind is ignored.

## The form

- One destination (`EntryFormDestination`), one view model, one screen, in `features/journal/.../form/`; `checkin/` and the editor's screen, view model and mood grid go. The cards (mood, trackers, people, text, photos) are their own files, and the screen talks to the view model through one actions interface instead of 17 callbacks.
- `SaveSettler` (an interrupted save) and `PhotoStaging` (picked photos waiting their turn) are shared pieces the form and the composer use.
- **After a save**, as today: a new entry from a face goes back to the timeline with its save moment; one from writing opens its read view, where "Find details" runs; an edit returns to the read view.
- **New people:** text with an unknown `@handle` asks after the save, whichever way the form was opened. A check-in's note does not ask today.
- **From Today,** the whole page shows at once with that person marked, since a mood is no longer required.
- **Time:** as before, a check-in follows the clock until it is moved, and something opened for writing keeps the time it was opened, so what was begun before midnight stays on that day.
- **Leaving** asks first when a new form holds anything beyond a face or the person from Today, or an edit differs from what was read. Text handed over by the composer always asks, since the composer has let go of it.
- **Across the update, nothing to do.** Tried on a phone (Android 12): installing an update closes the app's screens and drops their saved state, so neither an old draft nor an old route ever reaches the new version. A form left open is lost by any update, as it was before.

## The order

1. `SaveSettler`: one copy of the interrupted-save logic, nothing to see. Deleting an entry while it is being saved is refused in the editor too, as the check-in did already.
2. `PhotoStaging`: the same for photos.
3. The repository's one draft. `kind` is still written and read as today, since it decides which of the two screens ✎ opens.
4. The form, replacing both screens. From here every save writes `entry`, and ✎, the week line, the read view's title and `findSaved` no longer ask. The guide's page on writing changes with it.
5. Search's Kind filter goes, the last words, and the guide's screenshots.

Each is its own PR, and the app works after every one.
