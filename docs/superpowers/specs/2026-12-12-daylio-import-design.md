# Daylio import (design)

Status: draft for the owner's review, 2026-12-12. Size: a project, likely two PRs (data layer, then the screen).

## Why

Lattice replaces Daylio for its owner (see `2026-12-04-lattice-design.md`). The owner's Daylio history runs from 2020 to 2025, and losing it would make the switch a loss. Its 103 photos matter most: "I'd hate if we lost old photos from entries." The photos project was built so this import could reuse its storage path. The history also feeds the coming Insights phase, which needs months of mood and activity data.

## What the backup holds

Known only from the owner's content-free shape report (`tools/daylio_shape.py`, committed with this work) and screenshots of the activity list. Nobody but the owner reads the backup itself.

- A `.daylio` file is a zip: one JSON document (plain or base64; the parser accepts both) and one file per photo, with no extension.
- `dayEntries` (406): `datetime` (epoch ms), `timeZoneOffset` (ms), `year`/`month`/`day`/`hour`/`minute`, `mood` (an id into `customMoods`), `tags` (ids into `tags`, 0–12 each), `note` (up to about 1,900 characters, may be absent), `note_title` (rare, may be absent), `assets` (ids into `assets`, 0–5), `isFavorite`, `scaleValues` (always empty).
- `customMoods` (60): `id`, `custom_name`, `mood_group_id` (5 levels), `state`.
- `tags` (133): `id`, `name`, `id_tag_group`, `order`, `state` (2 values: active and archived), `icon` (a Daylio icon id, not an emoji).
- `tag_groups` (15): `id`, `name`, `order`. One whole group can be archived in Daylio.
- `assets` (103): `id`, `checksum` (32 hex characters), `type` (2 values, meaning unknown), `createdAt`.
- Also `metadata` (`number_of_entries`, `number_of_photos`, `backup_version`), plus goals, milestones, reminders, achievements, prefs and templates, which are ignored.
- No activity names an individual person (the owner checked the full list).

Facts confirmed by the owner's count-only import checks (2026-12-12), to be pinned by tests on invented fixtures:
- **Dates:** `month` is 0-based. For all 406 entries, the local time from `datetime + timeZoneOffset` matches `month + 1`, `day` and `hour`.
- **Photos:** each asset's file is the zip member whose last path segment is its `checksum`. Member paths start with `/`, are four folders deep, and the last folder is a 1–2 digit month. All 103 matched.
- **Asset types:** type 1 is JPEG (101 files). Type 2 is in the HEIF/MP4 family, 2 files in a different folder, most likely **videos**.
- **Activity states:** 82 active and 51 archived. 87 are used by at least one entry (67 active, 20 archived), and 46 never are.
- **Notes:** 34 of the 118 notes with text contain HTML-like tags, so Daylio stores rich text as HTML.
- **Symbols:** as Lattice would read them, notes hold no `#`, `+` or `@` tokens and 3 `~` tokens (2 of them digit-led, like "~5"). **Decision:** imported notes are read like any note. Neutralizing symbols isn't worth the code for 3 cases. The owner deletes the stray `~` in those notes afterwards if they want.

Still for the builder to confirm in tests: which `mood_group_id` is the best mood (Daylio's 1 is "rad"), and which `tags.state` value means archived (0 is likely active, since it is the larger group).

**Non-image assets (owner's decision):** only image assets are photos. The parser decides by content: JPEG, PNG, or an ISO-BMFF file whose brand is an image brand (`heic`, `heix`, `mif1`, `msf1`, `avif`).

Anything else (the owner's backup has 2, probably a video and an audio clip) isn't lost. After the import succeeds and before the restart (the picked file's permission may not survive a restart), a dialog offers "Save 2 other attachments…" and "Skip". Save opens a folder picker (SAF `OpenDocumentTree`). Each file is written unencrypted into that folder:
- **Name:** `daylio-<local date>-<n>.<ext>`.
- **Extension:** taken from the content: `mp4`, `m4a`, `mov`, `3gp`, or `bin` when unknown.
- **Only on request:** this is the owner's explicit choice to take those files out of the app, and nothing is written outside the app unless they pick a folder.

They're read from the same `.daylio` file again, so the app keeps no copy. If the owner dismisses the offer, nothing is saved. The confirm dialog counts photos and other attachments separately ("406 entries, 101 photos; 2 other attachments can be saved to a folder afterwards").

**Rich text (my call):** Lattice notes are plain text, so the note is turned into plain text. `<br>` and block ends become new lines, other tags are dropped, and HTML entities are decoded. Tests cover each case.

## Goals

- **Entry point:** "Import from Daylio" on the Data screen, visible in every build. It takes a `.daylio` file, shows a mapping step, and adds the history to the journal.
- **What comes in:**
  - every Daylio entry, at its original time and on its original local date;
  - its mood, mapped to a face;
  - its activities, mapped as the owner chooses;
  - its note, with the title as the note's first line;
  - its photos.
- **Photos:** every photo comes in through `PhotoStore.add`, the same "store from bytes" path the editor uses. It orients them, shrinks them if larger, strips metadata and encrypts them.
- **One transaction:** all or nothing. A bad file, or a failure partway through, leaves the journal as it was.
- **Insights-ready:** sleep comes in as values on the Sleep tracker, and every other activity keeps its full history.

## Non-goals and anti-goals

- **Nothing personal outside the phone.** No activity name, note text, mood name or photo goes into code, tests, logs, commits, issues or the vault. Defaults are generic rules, never a list of the owner's activity names.
- **Tests never touch the owner's real backup.** They use invented fixtures. The owner runs the real import on their own phone.
- **No contact from the import.** No activity is a person, so nothing writes `entry_contacts` ("a mention is never contact" holds).
- **No board clutter.** Imported trackers are off the board, so the check-in screen keeps its buttons.
- **Left behind:** goals, milestones, reminders, achievements, scales, favorites and Daylio's mood names and icons.
- **Not a sync.** It's a one-time import, with no export back to Daylio.
- **No causal copy.** No copy claims cause and effect.

## Approaches

1. **In-app import with a mapping screen (chosen).** The parser and importer run on the phone, in `core/data`. The owner maps activities while seeing their real names, which nobody else ever sees. The owner picked this ("a helper screen step … to map").
2. **A PC script that converts the `.daylio` into a Lattice backup zip, loaded with the existing Import.** No new UI, but it replaces the whole journal: a backup import is `replaceAll`. Mapping would mean editing a file of names on the PC. Rejected.
3. **Through the repositories on a settable clock,** the way the sample-data seeder works. This would reuse the save code, but each save is its own transaction, so a failure leaves half an import. `saveEntry` also can't carry taps. Rejected in favor of one importer transaction that reuses the repositories' row-building code.

## Design

### Flow

1. **Pick the file.** Data screen → "Import from Daylio" opens the SAF picker, the same one the backup import uses (zip and `application/octet-stream`).
2. **Read and check the file.** Off the main thread, with progress shown. The parser streams the zip and refuses:
   - anything that isn't a Daylio backup;
   - JSON with missing required fields;
   - references to unknown moods, activities or assets;
   - a photo the JSON lists but the zip lacks.

   Caps match the backup import: the zip 2 GB and the JSON 64 MB, both checked while streaming. Messages are plain:
   - "This file isn't a Daylio backup."
   - "This Daylio backup is damaged or incomplete."
3. **Refuse duplicates.** If any existing Lattice entry's `occurredAt` equals any Daylio entry's `datetime` to the millisecond, the import is refused with "This Daylio backup is already in your journal." Daylio times fall on exact minutes, and a Lattice save landing on the same millisecond is negligible. The rule needs no stored marker, and it still works after an export and import.
4. **Map the activities** (the mapping screen, below).
5. **Confirm.** An AlertDialog: "Add 406 entries and 103 photos from Daylio?" with "Import" and "Cancel".
6. **Import.**
   1. Photos go first, each through `PhotoStore.add`, with progress shown.
   2. Then one write transaction inserts the trackers to create, the entries, their tracker events, their text rows and their photo rows.
   3. A photo `PhotoStore.add` refuses (undecodable, or too big) is left out and counted. The entry still comes in.
   4. If the transaction fails, nothing is written. The photo files already stored have no rows, and the 24 h sweep removes them.
7. **Finish.** The other-attachments dialog comes first, if there are any (see above). Then the app restarts, as after a backup import, with the message "Imported N entries. M photos couldn't be included." The second sentence appears only when M > 0.

### Mapping screen

It lists the Daylio groups in Daylio's order. Each group shows its activities in order, each with how many entries use it. An activity no entry uses is hidden, since it has nothing to bring in.

Each activity row has one choice:
- **Tracker:** an existing tracker, or "New tracker".
- **Place:** a `~token`.
- **Context:** a `+token`.
- **Sleep hours:** only offered for names that look like hour ranges.
- **Skip.**

Each group header has "Set all to…", so a whole group (a group of places, say) changes in one tap. The sketch uses invented names:

```
Import from Daylio                       406 entries · 103 photos
Spots                                    [Set all to… ▾]
  park        120   [Place ▾]
  library      40   [Place ▾]
  road trip    14   [Context ▾]
Rest                                     [Set all to… ▾]
  6-8 hours   180   [Sleep hours (7 h) ▾]
  doze          9   [New tracker ▾]
…
                                         [Import]
```

**Generic defaults.** The owner mostly confirms, then changes the few groups that need it:

| Rule | Default |
|---|---|
| The name matches an existing **toggle** tracker's label or tag, ignoring case | that tracker |
| The name is an hour range ("1-4 hours", "6-8 hours", "10+ hours") | Sleep hours, the range's middle (2.5, 5, 7, 8.5, 9.5); "N+" counts as N |
| The activity is archived in Daylio, or sits in an archived group | New tracker, archived |
| The name matches an existing **count or value** tracker | New tracker labeled "<name> (Daylio)", with the row marked "Same name as your <label> tracker" so the owner sees it (my call: two trackers with one label would split that history) |
| Anything else | New tracker, off the board |

The owner's plan for their own list (decided in conversation, kept out of the repo by name):
- one group becomes places and a few groups become contexts, set with "Set all to…";
- old score-style buckets are skipped;
- an archived group of feelings stays archived trackers, the default.

**A yes/no activity is never mapped to a count tracker by default.** A Daylio activity is yes/no, so mapping it onto a count tracker would claim a count of 1 the data never held. The name-match rule therefore matches only toggle trackers. The screen still lets the owner pick a count tracker, and then the tap stores a count of 1.

### How things map

- **Entry kind:** every Daylio entry becomes a **check-in**, whether or not it has a note. Lattice's long entries can't carry tracker taps, and Daylio entries are a mood plus activities. An imported check-in's note can be long. The read view shows it in full and parses its tokens like any note.
- **Mood:** `Mood(valence = face.valence, energy = null)`. Daylio's best group maps to GREAT, and on down to AWFUL. Energy stays empty, because Daylio never recorded it.
- **Time:**
  - `occurredAt` is the entry's `datetime`.
  - `localDate` is the date at `datetime + timeZoneOffset`, so the entry lands on the day the owner saw in Daylio, whatever the phone's zone is now.
  - The builder cross-checks it against the `year`/`month`/`day` fields in a test.
  - `createdAt` and `updatedAt` are the import's `AppClock.now()`.
- **Trackers:**
  - a tracker or sleep choice writes a `tracker_events` row with source `tap`: value `null` for a toggle, 1 for a count tracker the owner chose, the hours for sleep. A value tracker other than Sleep isn't offered;
  - a new tracker gets a tag made from the name: lowercase, with runs of characters other than letters, digits and `_` replaced by `_`, and `_2`, `_3` on a clash;
  - its label is the Daylio name, with a neutral emoji (🏷️), kind toggle, `onBoard = false`, and `archived` as decided above.
- **Places and contexts:** written into the note's text as tokens, on a final line (`+road_trip ~park`), with names made the same way as tags. Then the normal text-row rebuild derives them, because the text is the source of truth.
- **Note:**
  - the title, if any, becomes the first line;
  - then the note, with Daylio's light formatting kept as plain text (the builder decides how to treat any HTML or markdown remnants, and tests it);
  - then the token line.

  An entry with no title, no note and no place or context has an empty note.
- **Photos:** in the entry's `assets` order, as `entry_photos` rows on that check-in.

### Where the code goes

- **`core/data/.../daylio`:** the parser (`DaylioBackup` model, streamed reading, validation), the default mapping rules and the importer. The importer runs one write transaction and shares the row-building code with `JournalRepository`, so mentions, contexts, places and text-tracker events come out exactly as a normal save makes them.
- **`features/settings`:** the Data screen button, `DaylioImportDestination` with the mapping screen and its ViewModel, and the strings.
- **`app`:** the picker wiring and the restart. The file is passed as a stream, never a whole `ByteArray`, and is never copied anywhere outside the app.
- The rules hold: AppClock for "now", repositories returning `DataResult` and rethrowing `CancellationException`, the AlertDialog for the import, and no network.
- **Logs:** counts and exception types only, never names, text or file names.

### Health Connect, later

The Health Connect phase reads health data beside the journal and matches it by day; it doesn't write into trackers. Daylio's sleep estimates and real watch data never overwrite each other. That phase can prefer measured sleep on any day that has it. Nothing in this import marks or reserves anything for it.

## Left to the builder

- Splitting the work into PRs under ~100 files (data layer first is expected), and the module and class names beyond those above.
- Progress UI details, the exact strings beyond those quoted, and how the mapping screen picks an existing tracker.
- Whether parsing stages the photos while reading the file, or reads the zip twice (once to check, once to import). Memory must stay bounded either way: photos are streamed one at a time.
- **Tests (JVM, on invented fixtures built in test code):**
  - the parser's refusals;
  - mood mapping;
  - `localDate` from the offset, across a zone and a DST change;
  - default rules;
  - tag naming and clashes;
  - token lines;
  - the duplicate refusal;
  - all-or-nothing on a failure mid-transaction;
  - a refused photo counted while its entry comes in;
  - no `entry_contacts` written.
- A device smoke run on the S10 with an invented `.daylio` file, never the owner's.
