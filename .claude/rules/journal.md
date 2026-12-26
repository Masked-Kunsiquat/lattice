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
- Five faces ringed in their mood colours (so the rows' bar colours can be learned), a text box, ↗ to the full editor and ➤ to save.
- `ComposerViewModel` saves a new ENTRY with the face as its mood: never a check-in, no "with" people. Unknown `@handles` go through the shared `UnknownHandlesSheet`. A face tap with a blank box opens the check-in.
- ↗ hands its text and face to `EntryEditorDestination(text, face)`, where a restored editor draft still wins.
- `@` suggestions are core/ui's `atWord`, `peopleMatching` and `PersonSuggestionRows`, shared with search. A pick inserts `atPickText`, shared with the editor: a space after the handle only where none follows.
- After a save, `ComposerMoment`: the row animates in (unless `reducedMotion()`), one true line for `COMPOSER_LINE_MS`, and the once-only reminder offer, which a swipe answers as "Not now".

## Entry editor (#165)
- It edits entries only: ✎ on a check-in opens the check-in screen (`openEditor(id, kind)`, #162).
- `EntryFormHeader` (Close, the date and time chips, the ⋮ menu with Delete when editing) is shared with the check-in. The content owns the discard guard for Close and system Back.
- An `@` pick replaces the whole word and inserts nothing past the draft cap. The "Shows as" preview renders the text like the timeline.

## Read view (#164) and photo viewer
- A day-part title (`loggedWhen`), the mood word and energy, the rendered text, tapped-tracker pills, a People card with contact modes (`JournalRepository.contactModes`; someone both "with" and mentioned is listed once), the "Find details" card and a photo grid.
- `PhotoViewerDestination`: a pager with pinch zoom and no share action.

## Save moment (`moment/`)
`SaveMoments` is its data and the once-only reminder offer. `MomentOverlay` shows over the check-in or editor after a NEW entry saves, never after an edit or a restored save; then the form closes once.

## Check-in (#129): `CheckInDestination(face, withPerson, entryId)`
- With no face, only "How are you?" and the five faces, Save disabled. After a face, one page: energy, trackers, people, note and photos.
- **Time:** a new check-in's chips follow the clock and it saves at save time until they are moved; then at that time (`EntryDraft.occurredAt`), which counts as an extra and is carried by the save marker.
- **Trackers:** board order, the first `TRACKERS_SHOWN` and "N more". "Today so far" comes from `JournalRepository.trackerDay`, a count adding this check-in's taps; display only, and only for a new check-in on today.
- **People:** the first 3 in `PeopleDao` order plus anyone selected or picked, who stay on the chips when unmarked (`picked` in `checkin_draft`, empty for older drafts). Each marked person has one `ContactModeRow`.
- **"Someone else"** (#199) opens features/people's picker through `onPickPeople`, wired in `App`. The choice comes back in this entry's `savedStateHandle` (`PICKED_PEOPLE`, set by `returnPickedPeople` only while the picker is right on top of a check-in). `setPeople` makes exactly those ids "with", keeps the modes of those kept, and waits until a restored form is read.
- **`withPerson`**, from Today: `seedWith` marks that person on a fresh form, taken once (`checkin_seeded_with`), so an unmarked seed does not come back after a restore. A restored draft wins. The seed alone does not count as an extra, and an archived seed is left out at save.
- **Leaving:** Close and Back ask "Discard this check-in?" once anything beyond the face is set.

### Editing a saved check-in (`entryId`, #162)
- Read once; a restored draft wins. The whole page is shown. Staged photos are restored keeping the entry's own.
- A tracker's several taps fold into one: a count adds them (no value counts 1), a toggle is one tap, a value is the last.
- Off-board or archived trackers it tapped follow the board's, and archived people it was with have chips; all are kept unless unmarked. Someone archived since the read is left out at save unless the check-in was already with them.
- A face or energy step left as read keeps the stored value exactly.
- Save calls `JournalRepository.saveEntry` with every part given (one transaction; only `source = tap` events and contacts are replaced; a part left null, as the editor leaves taps and people, is kept) and returns to the read view flagged to suggest. No save moment and no save marker: a restored edit's marker is dropped, never looked up.
- Close and Back ask "Discard changes?" only when the form differs from what was read. Delete closes the read view too. A new check-in requested over an edit opens on top of it.
