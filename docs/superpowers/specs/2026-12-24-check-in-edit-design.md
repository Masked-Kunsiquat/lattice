# Edit a saved check-in in the check-in screen (#162)

## Why

A saved check-in can't change its tracker taps or its "with" people today: ✎ opens the entry editor, which keeps them as they are and can change only the note, mood, energy, time and photos. A check-in logged in a hurry ("forgot I had coffee", "I was with Sam, not Alex") can't be put right. The owner decided (2026-12-22) that editing a check-in opens the check-in screen itself, filled in.

It's also the first step toward merging entries and check-ins (to be filed as its own issue, after v0.4.0): after this, the check-in screen holds everything an entry can, and the new update is written so it isn't tied to the check-in kind.

## Goals

- ✎ on a check-in's read view opens the check-in screen filled in with what was saved: face, energy, tracker taps, "with" people and their contact modes, note, photos.
- Every one of those can change, plus the date and time; Delete is in the screen.
- **An edit never loses what the screen didn't show.** A tap on a tracker that has since left the board (or been archived), and a "with" mark on someone since archived, show on the form, marked, and stay unless unmarked (owner, 2026-12-24).
- A **new** check-in gets the same date and time chips, defaulting to now, so yesterday evening's check-in can be logged the next morning (owner, 2026-12-24).
- The editor's check-in mode goes: after this, no route opens a check-in in the editor.

## Non-goals

- Merging the two kinds of entry (a separate issue after v0.4.0: database, backup format, search's Kind filter, Insights, Daylio).
- Writing features on the check-in note (the editor's `@` suggestions and "Shows as" preview stay in the editor).
- The composer: it keeps saving at now.

## Anti-goals (a failure even if it works)

- An edit that changes only the note drops a tap or a contact it held.
- A mention in the note becomes contact ("a mention is never contact" stands: only a "with" mark writes `entry_contacts`).
- A retried or restored save adds a second entry.
- A save moment (the new-entry celebration) after an edit.

## Approaches

1. **The check-in screen in an edit mode (chosen).** The screen that already has trackers and people gains a filled-in edit mode, a time and Delete. It moves the check-in screen toward being the one form for every entry, which the merge needs anyway.
2. **The editor gains trackers and people.** Two forms would then each carry trackers and people; the check-in screen's tiles and chips would be copied or moved. More work now and the wrong direction for the merge.
3. **A small "trackers and people" sheet on the read view.** Fast, but a third place that edits an entry, and still no way to change the rest in one go.

## The design

### Data (core/data)

- `CheckInDraft` gains `occurredAt: Instant? = null`: null is now (as today).
- `saveCheckIn(draft)` saves at `draft.occurredAt ?: now`, its `local_date` from that time.
- New `JournalRepository.updateCheckIn(id: Long, draft: CheckInDraft): DataResult<Long>`, in one write transaction under `journalPhotoLock`:
  - mood, energy, text (the note), `occurred_at` and `updated_at` change; `local_date` changes only if the time changed (the rule `saveEntry` follows); the kind is kept as stored (it does not check the kind, so the merge can use it);
  - the entry's events with `source = tap` are replaced by the draft's taps; events derived from text are left to the usual `rebuildTextRows` (which also rebuilds mentions, places and contexts);
  - its `entry_contacts` are replaced by the draft's "with" people (one row per person);
  - photos follow `replacePhotos` (a list replaces, null keeps), files deleted after the commit as today;
  - a missing entry is `AppError.DatabaseError.NotFound`.

### The screen (features/journal)

- `CheckInDestination` gains `entryId: Long? = null`. With an id, the screen loads that entry once into its form (a restored draft wins, as everywhere), with the whole page shown (the face is set).
- **Header:** Close, then date and time chips (the editor's pickers), then, when editing, a ⋮ menu with Delete behind a `ConfirmDialog` ("Delete this check-in?"). The chips replace the "Saturday evening" text. New check-ins show the chips too, set to now until changed.
- **Trackers:** the board's tiles, then a tile for every tracker this check-in has a tap on that isn't on the board (archived included), marked like any tapped tile.
- **People:** the first 3 plus anyone selected or picked (as now), plus anyone this check-in is "with" who is archived, marked. "Someone else" still searches only people who aren't archived.
- **"Today so far":** shown only for a new check-in set to today; hidden while editing and when the chips move a new check-in to another day.
- **Save (edit):** `updateCheckIn`, then back to the read view with no save moment. Taps on a deleted person are left out as today; archived people are kept.
- **Close and Back (edit):** "Discard changes?" only when the form differs from what was loaded.
- **Delete:** as the editor's delete: the read view closes too.
- **Restore:** the draft (`checkin_draft`) and staged photos come back as today. A save marker restored while editing needs no lookup: repeating an update writes the same values, so the form just unlocks.

### Navigation

- The read view's ✎: a check-in opens `CheckInDestination(entryId = id)`; an entry opens the editor as today.
- `EntryEditorViewModel` and its screen drop the check-in mode (`isCheckIn` and the "a check-in keeps a mood" handling in the form); `saveEntry` keeps refusing a check-in without a mood.

### Calls made after the builder check (mine, not the owner's)

- **A new check-in requested over an edit** (the launcher shortcut, the check-in reminder, Today's "Check in with {name}", a face tap): only a *new* check-in on top swallows the request, as today. Over an edit, a new check-in opens on top; the edit and its unsaved form stay underneath, and saving or closing the new one returns to it. Swallowing the request would land the owner on an old check-in's form, where they might overwrite it thinking it was new.
- **"Find details" after an edit save:** set the read view's suggest flag, as the editor does.
- **Chips left alone on a new check-in:** they follow the clock and the check-in saves at save time (`occurredAt` null, the marker without a time). Moving them counts as a change for "Discard this check-in?".
- **Off-board and archived tracker tiles** behave like any tile, their kind read from `TrackerRepository.all()`. Someone archived while an edit is open is kept only if the loaded check-in already had them.
- **A restored `EntryEditorDestination(id)` for a check-in** (from before this change, after process death): `saveEntry`'s refusal of a check-in without a mood is enough; nothing else is added.

## Left to the builder

- Loading several tap events for one tracker into the form's one tap: a count adds them (no value counts 1), a toggle is one tap, a value tracker takes the last value.
- How the date and time chips are shared between the editor and the check-in (move them to core/ui if both use them; CLAUDE.md's rule).
- Strings and test tags, following the editor's where they mean the same.
- Whether a deleted entry discovered at save time (deleted elsewhere while open) closes the screen or shows an error: do what the editor does.

## Tests that matter

- An edit that changes only the note keeps an off-board tracker's tap and an archived person's contact.
- An edit that unmarks a tracker and a person removes exactly those rows; a `#tracker` and an `@person` written in the note are rebuilt from the text and never become a tap or a contact.
- Moving an edit's time across midnight moves its `local_date`; saving without moving the time keeps it.
- A new check-in saved with the date moved to yesterday lands on yesterday; a restored save marker for it still finds it (`findSaved` with its time).
- A restored edit draft wins over the database; Close on an unchanged edit doesn't ask.
- Delete from the check-in screen removes the entry and closes the read view.
- ✎ on an entry still opens the editor; ✎ on a check-in opens the check-in screen.
- The check-in shortcut while an edit is open opens a new check-in on top; the edit's form is still there after closing it.
