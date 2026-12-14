# Hardening pass: drafts, stopped backups, start-up, pickers

Lattice is now the owner's daily journal, holding years of imported Daylio history. This pass closes the four open issues that can lose words, lose backups or stall start-up: #4, #5, #6 and #29. One PR.

## Goals and non-goals

- **Goal:** nothing the owner typed or picked is silently lost in the ordinary ways (switching apps, rotating); a stopped backup is visible; start-up never blocks the main thread on the database.
- **Non-goals:**
  - drafts surviving swipe-away, a crash or a reboot (that needs a draft table and Lattice's first migration; the owner chose not to, 2026-12-13);
  - picker results surviving process death while the picker is open (the owner picks again).

## Approaches considered (#4)

- **A. `SavedStateHandle` (chosen by the owner).** It covers Android killing Lattice in the background, which is how the owner switches away. It is the platform's standard mechanism (developer.android.com, "ViewModel saved state"), and the editors already use it for staged photos. No schema change.
- **B. A draft row in the encrypted database.** It also covers swipe-away, a crash and a reboot. Rejected: Lattice's first migration plus a "resume or discard" flow, for a case the owner says rarely happens.

## Design

### #4: drafts survive a background kill

- `EntryEditorViewModel` and `CheckInViewModel` write the editable form to their `SavedStateHandle` on every change, next to the staged photos they already save:
  - editor: text, mood, occurred-at;
  - check-in: mood (face and energy), tracker taps, the "with" people and their modes, the note (the check-in has no time field).
- On creation, a saved form wins over the database load for an existing entry and over the defaults for a new one. A saved form means the owner was editing.
- A draft whose encoded form is over 100,000 characters is not saved (Bundle size limit, which crashes on save; escaping can double the text). "Discard changes?" still guards Back. *(My call.)*
- Save and Discard clear the saved form.

### #5: warn when automatic backups stop

- `BackupFolderStore` records two more values:
  - `folderSetAt`, written when a folder is chosen;
  - `lastFailure`, written when a run gives up after `MAX_ATTEMPTS`.
- `AutoBackupSettings` exposes both.
- **Stale** means: a folder is set and `now − (lastBackup ?: folderSetAt) > 3 days`, read through `AppClock`. A pure function decides it, with JVM tests.
- **When stale:**
  - The Data screen shows a highlighted line: "Automatic backups have stopped. Last backup: <date>." or, if none has run, "No automatic backup yet." If the last run failed, it adds "The last try failed on <date>."
  - The Settings "Data" row shows "Backups stopped" as its supporting text.
- Copy never blames the owner.

### #6: open the database off the main thread

- `MainActivity.onCreate` sets a plain themed surface first. *(My call: no splash-screen library; the open takes about 100–300 ms.)*
- It then opens the database in `lifecycleScope` on `Dispatchers.IO`, and on the main thread shows `App(...)` or `KeyLostScreen`.
- The shortcut and the debug hooks run only after `App` is shown, as now (fresh start only). `onNewIntent` during the open only updates the pending shortcut, which `App` reads when it appears.
- A recreated activity repeats the open, which is fast once Koin holds the database.

### #29: picker results survive the activity being recreated

- `DocumentIo` keeps its pending callbacks in a process-wide `DocumentCallbacks` (a Koin single in `appModule`) instead of the activity-scoped object.
- A result that arrives at the recreated activity's launcher then reaches the callback the screen registered. Those callbacks only call ViewModel methods, and the ViewModel survives the recreation.
- Each callback is cleared on delivery, including a cancel.
- After process death the callback is gone and the pick is dropped, as today. The KDoc says so.

## Tests

- **#4:** a ViewModel test per editor: change the form, build a new ViewModel on the same `SavedStateHandle`, and the form is back. An over-cap text is not saved.
- **#5:** staleness truth table (no folder, fresh, stale with and without a last backup, last failure newer than the last backup), plus `DataViewModel` exposing the warning.
- **#6:** a device smoke on the S10 (cold start, key-lost path untouched); the logic is wiring.
- **#29:** a JVM test that a callback registered through one `DocumentCallbacks` user is delivered through another (simulated recreation), and a device smoke on the S10: export, rotate inside the picker, save, and the file is written.

## Left to the builder

The exact Saver/serialization shape per form, the Settings row wiring, and the copy's final punctuation.
