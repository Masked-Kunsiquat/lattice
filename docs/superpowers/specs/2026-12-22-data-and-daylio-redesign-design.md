# Data (backup and restore) and Daylio import redesign

Status: designed with the owner on 2026-12-22; layout approved from the clickable mockup (`docs/superpowers/mockups/data-redesign.html`: open it in a browser). Milestone v0.4.0, part of #129: the third of four Settings designs. Builds on the Settings home design (`2026-12-22-settings-home-redesign-design.md`), whose core/ui `StatusLine` and `StatusColors` it uses. Calls marked *(my call)* were proposed by the designer and not contested; check them while reading.

## Intent

The Data screen and the Daylio import carry most of Lattice's safety rules (CLAUDE.md "Export and import", "Daylio import"). Their layouts were built before the redesign: the Data screen is one long column of headings, paragraphs and buttons in which every warning, failure and note is red text, so "the file is not encrypted", "3 photos left out" and "backups stopped" look equally alarming, and a result ("Export saved.") lands in a card at the very bottom. The Daylio import's "Import" button sits at the end of a long mapping list.

**This is a restyle.** The goals are a calmer, ordered look built from core/ui, status colours that rank what matters, and results shown where they happened. **Anti-goal: every safeguard and every word of copy stays as it is** (see Safeguards).

## Safeguards that must not change

These are behaviour, not layout; the builder keeps them exactly and the existing tests guard them:
- Data: Back held from a confirmed import until the restart (`DataUiState.holdsBack`, `NavigationBackHandler`, `backEnabled`); "Replace everything?" (`ConfirmDialog`, with the file's counts, the warning and the photo warning); the restart dialog that can't be dismissed (and its photos-pending wording); controls disabled while busy or imported; `documents == null` disabling everything with "Export and import are not available on this device."; the resume re-checks (`refreshPhotoRecovery`, `recheckBackupHealth`).
- Daylio: Back held from the import until the restart (`holding`); the confirmation; the attachments dialog that can't be dismissed (Save or Skip); the done dialog that can't be dismissed; a refusal about the file returning to the first step, any other error keeping the mapping with its error; "Importing files is not available on this device." when `documents == null`.
- All copy: the strings stay, including every error, refusal and count. Only where a string is shown, and its colour, change.

## Goals

The mockup has two tabs (Backup & restore; Daylio import) and state buttons.

### Data screen ("Backup & restore")

- **Title:** "Backup & restore" *(my call: the home row's new name; the route and destination stay)*.
- **Order:** an optional photo-recovery card, then four `SectionCard`s *(my call: automatic backup first, since it has an ongoing state)*:
  1. **Photo recovery** (only when `photoRecoveryMessage` is set): a card bordered in the attention colour holding an attention `StatusLine` with the message.
  2. **Automatic backup:**
     - The status, the first that applies (the same order as the Settings home):
       1. Folder lost: problem, `lostMessage` (as today).
       2. Stopped: problem, `stoppedMessage` (as today, which already appends the last failed try when there is one; tag `auto-backup-stopped`).
       3. **Last try failed, not stopped** (new on this screen): attention, "Last backup: {date}. The last try failed on {date}." (`data_last_backup` then `data_backup_last_try`'s sentence). Today the Data screen shows a failure only inside the stopped message, so `AutoBackupUiState` gains `recentFailure: Instant?`: the stored `lastFailure` when it came after `lastBackup` (or there is no backup) and backups haven't stopped *(my call)*.
       4. Photos left out: attention, "Last backup: {date}" then `leftOutMessage` (as today).
       5. Last backup: good, "Last backup: {date}" (today's string and today's `yyyy-MM-dd HH:mm` format: no copy change here).
       6. A folder with no backup yet: muted, "Last backup: none yet" (today's strings).
       7. No folder: nothing beyond the explainer and "Choose backup folder".
     - The Data screen keeps its own fuller strings and date format, so the home's short lines and these say the same thing at two lengths.
     - "Folder: {name}" (muted) when a folder is set.
     - The explainer (`data_auto_backup_explainer`) without its last sentence, which becomes an attention `StatusLine` "Backups are not encrypted." *(my call: the string is split in two)*.
     - A folder error (`auto.error`, "Could not use that folder: …") as a problem `StatusLine`.
     - The load error (tag `auto-backup-load-error`) as a problem `StatusLine` with Retry, as today.
     - Buttons: "Choose backup folder" or "Change backup folder" (outlined), and "Turn off automatic backup" (text), as today.
  3. **Export:** the explainer, the warning as an attention `StatusLine` ("The file is not encrypted. …"), the "Export to file" button.
  4. **Restore a Lattice backup** *(my call: the heading; the button keeps "Import from file")*: the explainer and the button.
  5. **From Daylio** (only when `onDaylioImport != null && documents != null`, as today): the explainer and the "Import from Daylio" button.
- **Not available:** with `documents == null`, today's "Export and import are not available on this device." shows as a muted line at the top of the page, above the cards, and every button stays disabled as today *(my call: it used to sit at the bottom)*.
- **Busy:** the progress bar sits inside the card whose action is running (export or import), not at the top *(my call)*.
- **Results in place** *(my call)*: a result shows as a `StatusLine` inside the card it came from, with a ✕ dismiss button (content description "Dismiss") that calls `clearMessage`, replacing the bottom card and its OK:
  - Export: "Export saved." (good); "Export saved. N photos couldn't be included." (attention); "Export failed: …" (problem).
  - Import: the read failures, refusals and "Import failed: …" (problem).
  - To place them, `DataUiState.message` gains the card it belongs to (`DataMessage(text, card, kind)`, with `card` Export or Import and `kind` the `StatusLine` status) *(my call)*; `DataViewModel` sets it where it sets the message today.
- **Dialogs** keep their content and behaviour; they take the theme's look only.

### Daylio import

- **Step indicator** *(my call)* under the title: "① File ② Match ③ Import", the current one in the accent colour and bold; TalkBack reads "Step N of 3". Idle, Reading and Failed are step 1; Mapping is 2; Importing, SavingAttachments, Attachments and Done are 3.
- **Step 1 (File):** a card with the intro text, a refusal (`Failed`) as a problem `StatusLine`, and the button "Choose Daylio backup" or, after a refusal, "Choose another file". While reading: a working `StatusLine` "Reading the backup…" with an indeterminate bar.
- **Step 2 (Match):**
  - A summary card: "N entries · N photos · N other attachments" as its heading, then the hint (`daylio_mapping_hint`).
  - A mapping error (`state.error`, "… Nothing was added; your choices are kept.") as a problem `StatusLine` at the top.
  - One card per Daylio group, its name as the heading with "Set all to…" (the existing menu) at the right; each activity row: the name, "N entries" (plus "· archived in Daylio"), and its choice menu at the right (options and labels as today, Sleep hours included).
  - The "Same name as your {label} tracker" warning as an attention `StatusLine` under its row (only when the choice is New tracker, as today).
  - **"Import N entries"** pinned at the bottom, always visible *(my call: the count in the label, a new plural string)*; it opens the confirmation as today.
- **Step 3 (Import):** a card with a working `StatusLine`, "Adding photos: N of M" with a determinate bar, then "Adding entries…" with an indeterminate one, then "Saving the other attachments…"; once written, a good `StatusLine` "Imported.". The attachments dialog and the done dialog appear over it, unchanged.

## Inventory: what the screens do today, and where each goes

| Today | In the redesign |
|---|---|
| Data: progress bar at the top while busy | In the working card |
| Data: photo recovery message (red) | Attention card at the top |
| Data: Export heading, explainer, red warning, "Export to file" | Export card; warning as attention |
| Data: Import heading, explainer, "Import from file" | "Restore a Lattice backup" card |
| Data: Daylio explainer and button (when available) | "From Daylio" card |
| Data: Automatic backup heading and explainer | Automatic backup card; "not encrypted" split out as attention |
| Data: load error + Retry (`auto-backup-load-error`) | Problem line + Retry |
| Data: lost folder, folder error, stopped (`auto-backup-stopped`) messages (red) | Problem lines (keep the tag) |
| Data: "Folder: …", "Last backup: …" / "none yet", photos left out (red) | Folder line; status line (good / muted / attention) |
| Data: Choose/Change folder, Turn off | Kept |
| Data: "not available on this device" | Kept |
| Data: result card at the bottom with OK | Result line in its card with ✕ |
| Data: Replace everything? confirm; restart dialog (photos-pending variant); Back held | Unchanged |
| Daylio: intro, Choose / Choose another, refusal card, unavailable text | Step 1 card; refusal as problem line |
| Daylio: Reading… | Working line, step 1 |
| Daylio: summary, hint, mapping error card, groups with Set all to…, rows with menus, same-name warning, Import at the end | Step 2 cards; warning as attention; Import pinned with its count |
| Daylio: confirmation dialog | Unchanged |
| Daylio: photos progress, Adding entries…, Saving attachments…, Imported. | Step 3 card with working / good lines |
| Daylio: attachments dialog (Save / Skip), done dialog, Back held | Unchanged |

## Non-goals and anti-goals

- **No behaviour change** in export, import, auto-backup, recovery or Daylio import (see Safeguards).
- **No copy change** except the new pieces named above (the Daylio button's count, "Backup & restore", "Restore a Lattice backup", "From Daylio", the step labels, "Dismiss", and splitting the auto-backup explainer).
- **No data or format change.**

## Constraints

- **Build from core/ui:** `SubPageScaffold`, `SectionCard`, `StatusLine`/`StatusColors` (from the Settings home design: build that first, or in the same PR), `ConfirmDialog`, `Spacing`.
- **Screen text in compose resources;** counts as plurals.
- **Tests:** every existing Data and Daylio test keeps passing (retarget only where a layout change requires it, never a behaviour assertion). New tests cover:
  - each result landing in its card with the right status, and ✕ clearing it;
  - the auto-backup status per state (the seven), with the problem/attention/good kinds;
  - `recentFailure`: set when the last failure is after the last backup and not stopped; null otherwise (including when stopped, whose message already names it);
  - the photo-recovery card shown only with its message;
  - the progress bar inside the working card;
  - the Daylio step indicator per state, and the pinned Import button's count;
  - the same-name warning as an attention line.
- **One PR,** after (or with) the Settings home PR that adds `StatusLine`.

## Approaches considered

- **Chosen: restyle both screens in place,** keeping `DataViewModel` (gaining the message's card and kind, and `recentFailure`) and `DaylioImportViewModel` unchanged in behaviour.
- **Split the Data screen into sub-pages** (backup, export, restore): fewer things per page, but more taps for rare actions and more routes to hold Back on. Rejected.
- **Snackbars for results:** they vanish, and an import refusal deserves to stay until read. Rejected for the in-card line.

## Left to the builder

- Sizes within `Spacing`.
- The ✕ dismiss's exact control (an icon button inside the `StatusLine` row or beside it).
- Tags for new pieces (keep `auto-backup-load-error` and `auto-backup-stopped`).
