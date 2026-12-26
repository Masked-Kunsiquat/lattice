---
paths:
  - "features/journal/**"
---

# features/journal: the timeline, entries and the check-in

Photos, restored drafts and save markers are in `photos.md`; the search screens in `search.md`; suggestions in `suggestions.md`.

## Timeline (#129)
- Today is at the bottom: a `LazyColumn(reverseLayout = true)` over newest-first data, each day emitted as its rows and then its heading. `TimelineViewModel.today` is read again on resume and at each midnight.
- **Scrolling:** a composer save always brings its own new row into view, even scrolled back (`newestSaved`, kept by the composer's view model until the row's entrance has played once). Any other new newest row is scrolled to only when the list still showed the old one (`followsNewest`), so a return with nothing new keeps its place.
- **`WeekStrip`:** a reversed `HorizontalPager` of 7 days ending today, back to the first entry's week. Each day shows its face, ringed with one arc per mood in logged order, a tie going to the day's last mood (`DayMark`), or a dot. A tap scrolls to that day or the nearest earlier one.
- **`EntryRow`** is shared with search: a mood-colour bar, tokens rendered by core/data's `renderTokens` with handles as names (`JournalRepository.handleNames`), tapped trackers and "with" people as `TagChip`s. Search rows use `highlightRendered`.

## Composer (`timeline/composer/`)
- Five faces ringed in their mood colors (so the rows' bar colors can be learned), a text box, ↗ to the entry form and ➤ to save.
- `ComposerViewModel` saves a text with the face as its mood; the form holds the rest. Unknown `@handles` go through the shared `UnknownHandlesSheet`. A face tap with a blank box opens the form.
- ↗ hands its text and face to `EntryFormDestination.write(text, face)`, where a restored draft still wins.
- `@` suggestions are core/ui's `atWord`, `peopleMatching` and `PersonSuggestionRows`, shared with search. A pick inserts `atPickText`, shared with the form: a space after the handle only where none follows.
- After a save, `ComposerMoment`: the row animates in (unless `reducedMotion()`), one true line for `COMPOSER_LINE_MS`, and the once-only reminder offer, which a swipe answers as "Not now".

## Read view (#164) and photo viewer
- A day-part title (`loggedWhen`), the mood word and energy, the rendered text, tapped-tracker pills, a People card with contact modes (`JournalRepository.contactModes`; someone both "with" and mentioned is listed once), the "Find details" card and a photo grid.
- `PhotoViewerDestination`: a pager with pinch zoom and no share action.

## Save moment (`moment/`)
`SaveMoments` is its data and the once-only reminder offer. `MomentOverlay` shows over the form after a NEW entry saves, never after an edit or a restored save; then the form closes once.

## The entry form (`form/`, #180): `EntryFormDestination`
One form for every entry, new or saved before (design: `docs/superpowers/specs/2026-12-26-one-kind-of-entry-design.md`). Any of a mood, energy (needs a mood), trackers, "with" people, text and photos; one of them is enough to save. `EntryFormViewModel` is given its `FormStart` by the route; the cards call it through `EntryFormActions`.
- **Ways in:** `checkIn(face, withPerson)` (the timeline's faces, the shortcut, Today), `write(text, face)` (the composer's ↗) and `edit(id)` (✎). What a new form was opened with is taken once (`form_seeded`), so it doesn't come back after a restore once cleared. A restored draft wins.
- **Two orders** (`EntryFormUiState.writing`): mood first with everything showing, or text first with trackers and people behind one button, which is open already when there is a tap or a person. A new form's order is its way in ("Write instead" changes it, `form_writing`); an edit writes first only if the entry has text and neither taps nor "with" people.
- With no face, person or anything else, a check-in shows only "How are you?", the five faces and "Write instead". Once the page has shown, it stays.
- **Mood:** a second tap on the chosen face clears it and its energy. An edit's face or energy left as read keeps the stored value exactly.
- **Time:** a check-in's chips follow the clock and it saves at save time until they are moved. One opened for writing keeps the time it was opened (`form_opened`), so something begun before midnight stays on that day.
- **Trackers:** board order, the first `TRACKERS_SHOWN` and "N more". "Today so far" comes from `JournalRepository.trackerDay`, a count adding this form's taps; display only, and only for a new entry on today. An edit folds a tracker's several taps into one: a count adds them (no value counts 1), a toggle is one tap, a value is the last.
- **People:** the first 3 in `PeopleDao` order plus anyone selected or picked, who stay on the chips when unmarked. Each marked person has one `ContactModeRow`. Only this card writes contact; a name in the text is a mention.
- **"Someone else"** (#199) opens features/people's picker through `onPickPeople`, wired in `App`. The choice comes back in this entry's `savedStateHandle` (`PICKED_PEOPLE`, set by `returnPickedPeople` only while the picker is right on top of a form). `setPeople` makes exactly those ids "with", keeps the modes of those kept, and waits until an edit is read.
- **An edit loses nothing it didn't show:** off-board or archived trackers it tapped follow the board's, and archived people it was with have chips; all are kept unless unmarked. Someone archived since the read is left out at save unless the entry was already with them.
- **Text** (`EntryTextField`): `@` suggestions, token colors and "Shows as" in both orders. `textBudget` keeps it within what the saved draft can hold with `DRAFT_RESERVE` free for everything else, and the composer cuts to the same. The view model replaces the field's text only when `textGeneration` goes up, since the state arrives a moment after a keystroke.
- **Save** (`JournalRepository.saveEntry`): then "Add people?" for unknown handles, then a new entry's save moment, then `onFormSaved`: a check-in closes, a new written entry shows its read view, an edit returns to it flagged to suggest. The form is locked from the save on. An edit has no moment and no save marker.
- **Leaving:** Close and Back ask "Discard changes?" when an edit differs from what was read, or a new entry holds more than it was opened with (a face alone never asks; a handed text always does). Delete is in the ⋮ menu of an edit and closes the read view too.
- A new check-in requested over another form opens on top of it; over a new check-in it is ignored.
- **`entries.kind`** is left over: every save and the Daylio import write `entry`, old rows may hold `checkin`, and nothing reads it but the backup. An app update closes any open form, so no draft crosses versions.
