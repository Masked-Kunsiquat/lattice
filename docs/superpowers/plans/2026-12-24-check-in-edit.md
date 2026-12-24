# Edit a saved check-in in the check-in screen: implementation plan (#162)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** ✎ on a check-in opens the check-in screen filled in, where everything (face, energy, taps, "with" people and modes, note, photos, date and time) can change and Delete lives; a new check-in gets the same date and time chips.

**Architecture:** core/data gains `CheckInDraft.occurredAt` and `JournalRepository.updateCheckIn`, which replaces only `source = tap` events and `entry_contacts` in one transaction. `CheckInViewModel` reads the route's `entryId` from its `SavedStateHandle` (Navigation puts route arguments there by name) and, with one, loads the entry once into its form, keeping a `Loaded` baseline for "changed" and for what the form must not lose. The editor's date/time chips, pickers and ⋮ Delete menu move into one journal-internal header both forms use; the editor's check-in mode goes.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Room KMP, Navigation Compose (type-safe routes), Koin.

**Spec:** `docs/superpowers/specs/2026-12-24-check-in-edit-design.md`

## Global Constraints

- "A mention is never contact": only a "with" mark writes `entry_contacts`.
- Text is the source of truth: text-derived events, mentions, places and contexts come only from `rebuildTextRows`.
- Repositories return `DataResult<T>`, rethrow `CancellationException`.
- Clock only through `AppClock`.
- Strings in compose resources; tests compare English; invented data only; log only exception types.
- No save moment after an edit; a retried or restored save never adds a second entry.
- Whole branch under ~80 changed files.

## Review Focus

1. A check-in whose stored valence or energy isn't a face/step value (restored backup, old editor), edited only in its note: the mood must stay exactly as stored, not snap to the nearest face.
2. A check-in with two tap events on one COUNT tracker (Daylio) edited only in its note: the day's total stays the same (folded into one tap holding the sum).
3. The check-in shortcut while an edit is open: a new check-in opens on top (not `launchSingleTop` onto the edit, which would reuse the edit's entry and view model), and closing it finds the edit's form intact.
4. A restored edit with a save marker: no `findSaved` lookup (it could match some other new check-in and close the form as saved); the form just unlocks.
5. Someone archived after the edit opened who was not "with" in the loaded check-in is left out at save; one who was is kept.

---

### Task 1: Data: `occurredAt` and `updateCheckIn`

**Files:**
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/model/Models.kt` (`CheckInDraft`)
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/db/dao/JournalDao.kt`
- Modify: `core/data/src/commonMain/kotlin/com/lattice/core/data/repository/JournalRepository.kt`
- Test: `core/data/src/jvmTest/kotlin/com/lattice/core/data/repository/CheckInUpdateTest.kt` (new)

**Interfaces:**
- Produces: `CheckInDraft(mood, taps, with, note, photos: List<PhotoRef>? = null, occurredAt: Instant? = null)`; `suspend fun JournalRepository.updateCheckIn(id: Long, draft: CheckInDraft): DataResult<Long>`; DAO `deleteTapEvents(entryId)`, `deleteContacts(entryId)`.

- [ ] Tests (fail first): `aNoteOnlyUpdateKeepsAnOffBoardTapAndAnArchivedContact` (walk archived, Sam archived with CALL; update with same taps/with and a new note: same tap rows, contact with CALL, note changed, kind CHECKIN); `unmarkingRemovesExactlyThoseRowsAndTextNeverBecomesTapOrContact` (two taps, two people; update keeps one of each, note `#coffee(2) @sam`: coffee is a TEXT event, Sam is mentioned and not "with" unless marked); `movingTheTimeAcrossMidnightMovesTheDate`; `keepingTheTimeKeepsTheStoredDate` (zone changed, as `editKeepsStoredLocalDateWhenOccurredAtUnchanged`); `aNullTimeKeepsTheStoredTime`; `aNewCheckInAtYesterdayLandsOnYesterdayAndFindSavedFindsIt`; `updatingAMissingEntryIsNotFound`; `aPhotoListReplacesAndNullKeeps` (removed file deleted from the store after commit); `aFailedUpdateChangesNothing` (tracker 9999: note, taps and contacts as before).
- [ ] Implement: `saveCheckIn` saves at `draft.occurredAt ?: now`; `updateCheckIn` under `journalPhotoLock` in one write transaction: entry row (mood, energy, text, occurred_at, updated_at; `local_date` only if the time changed; kind kept), `rebuildTextRows`, `deleteTapEvents` + insert taps as TAP, `deleteContacts` + insert one row per person, `replacePhotos`; files deleted after commit.
- [ ] Run `:core:data:jvmTest --tests "*CheckInUpdateTest*" --tests "*JournalRepositoryTest*"`, commit.

### Task 2: Shared entry header (date/time chips, pickers, ⋮ Delete)

**Files:**
- Create: `features/journal/src/commonMain/kotlin/com/lattice/features/journal/entry/EntryFormHeader.kt`
- Modify: `features/journal/.../entry/EntryEditorScreen.kt`, `EntryEditorViewModel.kt`, `strings.xml`
- Test: `EntryEditorContentTest.kt`, `EntryEditorViewModelTest.kt`

**Interfaces:**
- Produces: `@Composable internal fun EntryFormHeader(closeText: String, onClose: () -> Unit, local: LocalDateTime, zone: TimeZone, today: LocalDate, timeEnabled: Boolean, onOccurredAt: (Instant) -> Unit, onDelete: (() -> Unit)?, tagPrefix: String)`: tags `"$tagPrefix-close"`, `"$tagPrefix-more"`, `"$tagPrefix-delete"`, and the chips' `entry-date`, `entry-time`, `entry-date-picker`; the pickers close when `timeEnabled` turns false. `onDelete` only opens the menu item: the caller owns its `ConfirmDialog`.
- [ ] Drop the editor's check-in mode (`isCheckIn`, `CheckInModeEditor`, the `clearMood` guard; strings `editor_edit_check_in`, `editor_tracked`, `editor_with`) and its tests (`checkInModeIsUnchanged`, `editingCheckInKeepsTaps`, `checkInMoodCannotBeCleared`); the editor's long form uses `EntryFormHeader(tagPrefix = "editor")`. `saveEntry` keeps refusing a check-in without a mood (repository test stays).
- [ ] Existing editor content tests (header, pickers, delete) pass unchanged; commit.

### Task 3: Check-in view model: edit mode and the time

**Files:**
- Modify: `features/journal/.../checkin/CheckInViewModel.kt`, `CheckInUiState.kt`
- Test: `features/journal/src/jvmTest/.../checkin/CheckInEditTest.kt` (new), `CheckInViewModelTest.kt`

**Interfaces:**
- Consumes: Task 1.
- Produces: `CHECKIN_ENTRY_ARG = "entryId"` (the route property's name); `CheckInViewModel(journal, trackers, people, photoStore, savedState, clock, moments)` unchanged; `setOccurredAt(at: Instant)`, `delete()`; `CheckInUiState` gains `editing: Boolean`, `changed: Boolean`, `occurredAt: Instant?`, `zone: TimeZone`, `timeEditable: Boolean`, `deleted: Boolean`, `notFound: Boolean`.
- Loading rules: TAP events only; COUNT adds them (no value counts 1), TOGGLE one tap (null), VALUE the last value given; kinds from `TrackerRepository.all()`. Modes from `contactModes(id)`. The face is `Face.nearest(valence)`, energy `EnergyStep.nearest`; at save a face or step left unchanged writes the stored valence or energy as it was.
- Tiles: board, then every tracker the loaded entry or the form taps that isn't on the board (archived included). Chips: as now, then archived people the loaded entry was "with". At save, the live people are the unarchived plus those archived people.
- Changed: loaded and (adding photos, or face, energy, taps, with, note, photo names or time differ). The draft is mirrored only when changed (edit) and not before the load.
- Restore: draft wins; staged photos restored with `kept` = the entry's own; a save marker while editing is dropped (no lookup) and no marker is written for an edit.
- New check-in: `occurredAt` null follows the clock (marker without a time); set, it's in the draft and marker and counts as an extra. "Today so far" only for a new check-in on today.
- [ ] Tests (fail first) in `CheckInEditTest`: `anEditLoadsWhatWasSaved` (face, energy, folded count 2+1=3, toggle, value last, modes, note, photos, time, editing); `aNoteOnlyEditKeepsEverythingElse` (off-board walk tap, archived Sam IN_PERSON, mood Mood(0.3, 0.2) stays exact, timeline size 1, no moment); `unmarkingATrackerAndAPersonRemovesThem`; `aRestoredEditDraftWins`; `anUnchangedEditIsNotChanged`; `aRestoredEditMarkerUnlocksWithoutALookup`; `deleteRemovesTheEntry`; `aMissingEntryIsNotFound`; `someoneArchivedDuringTheEditIsLeftOut`; `todaySoFarIsHiddenWhileEditing`; `aStagedPhotoRestoreKeepsTheEntrysOwnPhotos`. In `CheckInViewModelTest`: `aNewCheckInMovedToYesterdayLandsThere` (and a marker restore with its time finds it, one entry); `todaySoFarIsHiddenForAnotherDay`.
- [ ] Implement, run `:features:journal:jvmTest --tests "*CheckIn*"`, commit.

### Task 4: Check-in screen: header, edit close/delete, navigation

**Files:**
- Modify: `checkin/CheckInScreen.kt`, `JournalNavigation.kt`, `entry/read/EntryScreen.kt`, `shared/.../App.kt`, `strings.xml` (`delete_check_in_title` "Delete this check-in?"; drop `checkin_time`)
- Test: `CheckInContentTest.kt`, `NavOptionsTest.kt`

**Interfaces:**
- Produces: `CheckInDestination(face: Face? = null, withPerson: Long? = null, entryId: Long? = null)`; `NavController.openEditor(id: Long, kind: EntryKind)`; `shouldNavigateToCheckIn(newCheckInOnTop: Boolean)`; `navigateToCheckIn` swallows only a new check-in on top and opens over an edit without single-top; `checkInScreen(onDone, onEdited: (Long) -> Unit, onDeleted: (Long) -> Unit, onOpenPeople, notifications)`; `EntryScreen(onEdit: (EntryKind) -> Unit)`; `entryScreen(onEdit: (id: Long, kind: EntryKind) -> Unit, …)`. App wires `onEdited` to `onEditorSaved(id, wasNew = false)` and `onDeleted` to `onEditorDeleted(id)`.
- [ ] Tests (fail first): content: `theHeaderShowsDateAndTimeChipsAndNoMenuForANewCheckIn`; `anEditDeletesBehindAConfirm` ("Delete this check-in?"); `closingAnUnchangedEditLeavesAtOnce`; `closingAChangedEditAsksToDiscardChanges` ("Discard changes?"); `aMovedTimeIsAnExtra`. Nav: `editingACheckInOpensTheCheckInScreen` / `editingAnEntryOpensTheEditor`; `theShortcutOverAnEditOpensANewCheckInOnTop` (pop returns to the same back-stack entry, id unchanged); `aNewCheckInOnTopSwallowsTheShortcut`; `theEntryIdReachesTheSavedState`; `anEditSaveReturnsToTheReadViewAndAsksForSuggestions`; `deletingFromACheckInEditLeavesTheReadViewToo`.
- [ ] Implement; update CLAUDE.md's check-in and editor text; run the journal and shared checks; commit.
