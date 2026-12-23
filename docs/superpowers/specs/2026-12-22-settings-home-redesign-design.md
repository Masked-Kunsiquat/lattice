# Settings home, Reminders, Suggestions and Licences redesign

Status: designed with the owner on 2026-12-22; layout approved from the clickable mockup (`docs/superpowers/mockups/settings-redesign.html`: open it in a browser), with colour-coded status lines added at the owner's request. Milestone v0.4.0, part of #129: the first of four Settings designs (the others: the tracker board; Data and Daylio import; categories and labels). Calls marked *(my call)* were proposed by the designer and not contested; check them while reading.

## Intent

Settings was built before the v0.4.0 redesign. The home is seven text rows with fixed subtitles and dividers, and the small pages are bare columns of switches and buttons. The goals:
- Settings looks like the rest of the app, built from the shared core/ui pieces (cards, as the person page groups its parts).
- The home says what things are set to (a reminder's time, whether backups are working), so the owner doesn't have to open each page to find out.
- States read at a glance: a status is colour-coded, with an icon, so "Ready", "working" and "something's wrong" look different (owner's request).

## Goals

The mockup has four tabs (Home, Reminders, Suggestions, Licences) and state buttons for backups, notifications and Gemini Nano.

### 1. Status colours and the status line (new core/ui pieces)

- **`StatusColors`** in core/ui `theme/` beside `MoodColors`, provided by `LatticeTheme` as `LocalStatusColors`, with light and dark sets:
  - **good** (a green), **working** (a blue), **attention** (an amber), **problem** (the theme's `error`).
  - good, working and attention are **fixed tones, never taken from the colour scheme** *(my call)*. Lattice's primary is itself amber (`latticePrimaryLight` 0xFF855300), so a "working = primary" rule would make working and attention look alike, and with dynamic colour primary can land on green, near good. The mockup's tones are placeholders.
  - A test (`StatusColorsTest`, like `MoodColorsTest`) checks, in light and dark: each tone against the surfaces it's shown on (`surface`, `surfaceContainerLow`) at a contrast ratio of at least 4.5:1, so status text stays readable; and every pair of the four (with `error` as problem) at least 20 apart in CIELAB ΔE, so the states stay distinct. With dynamic colour on, the surfaces stay near neutral, so fixed tones hold.
- **`StatusLine(status, text, modifier)`** in core/ui `components/`: an icon and the text, both in the state's colour, `bodyMedium` with medium weight. The status is an enum (`Good`, `Working`, `Attention`, `Problem`), each with its own icon:
  - Good: `check_circle`;
  - Working: a small `CircularProgressIndicator` (still, not spinning, when `reducedMotion()`);
  - Attention: `warning`;
  - Problem: `error`.
  - **Colour is never the only signal:** the icon and the words carry the state too. The icon is decorative, and TalkBack reads the text.
  - New icons go through `tools/fetch_icons.py` and `LatticeIconsTest`, as CLAUDE.md says.
- **Form errors don't change:** a field's "Enter a name." or a save's "Couldn't save" stays plain `colorScheme.error` text. `StatusLine` is for the state of something (a setup, a backup, a permission).
- **Where it's used:** in this design, the Nano status, the home's backup line and the notifications-off banner. The later Data, Daylio import and entry read view (Find details card) designs pick it up for their statuses. Insights keeps its mood colours.

### 2. Settings home

- The title "Settings" (`headlineSmall`, as today), then three `SectionCard`s with titles, each holding rows. A row is the title, a muted subtitle, and a trailing ›, and the whole row is one tap target (no dividers):
  - **Your journal:** Tracker board ("N on the board", from `TrackerRepository.board()`: a Daylio import can add many unarchived trackers that aren't on the board, and the row is about the board) *(my call)*, and **Labels & categories** ("Family, Friend, Work · N categories": the first three label names as stored, "…" when there are more, and the count of shown categories). *(Updated 2026-12-22: the labels and categories design joins the two screens into one tabbed screen, so the home has one row for both; see `2026-12-22-labels-and-categories-redesign-design.md`.)*
  - **Reminders & suggestions:**
    - Reminders: "Digest 7:00 PM · Check-in off", "Digest paused until Dec 29 · Check-in 9:00 PM", "Off" when both are off.
    - Suggestions: "On" or "Off". The home never starts a Nano status check, because that can start a model download *(my call)*.
  - **Data:**
    - Backup & restore, the first that applies *(my call: the states mirror what the Data screen already reports)*:
      1. Folder lost (`folderLost`): problem, "Backup folder lost".
      2. Stopped (`backupStoppedFlow`'s rule, re-checked on resume): problem, "Backups stopped".
      3. A failure since the last success (`lastFailure` after `lastBackup`): attention, "Last backup {date} · the last try failed".
      4. Photos left out by the last run (`lastPhotosLeftOut > 0`): attention, "Last backup {date} · N photos left out" (a plural).
      5. A recent success: good, "Last backup {date}".
      6. A folder set, no backup yet: muted, "Automatic backups on · first one soon".
      7. No folder: muted, "Automatic backups off".
      - Where `AutoBackupSettings` isn't bound: the usual "Export or import everything".
    - Open-source licences, only where a `LicenceSource` is bound (as today).
- **Footer:** "Lattice {version}" and "Everything stays on this phone.", small and muted, centred.
  - The version comes from a new optional `AppInfo` (an interface in features/settings with `versionName`), bound by the app module from the package's version name, like `LicenceSource`. Where it's unbound, the version line is hidden *(my call)*.
- **`SettingsHomeViewModel`** (new) reads the subtitles' flows: `ReminderSettings`, `SuggestionSettings`, `TrackerRepository` (board count), `RelationshipRepository` (label names), `PersonMemoryRepository` (shown categories count), and `AutoBackupSettings` if bound (`getOrNull`, as the route does today) with `AppClock` for the stopped rule. It moves the backup-stopped logic out of the route into the view model, keeping the resume re-check. Until a flow first emits, its row shows its static subtitle (today's strings), never a wrong value.

### 3. Reminders

- `SubPageScaffold` "Reminders"; loading (no controls until the stored values are in), the load error with Retry, and the scheduling-failed snackbar all as today.
- **Notifications off:** a card bordered in the attention colour, holding an attention `StatusLine` "Notifications are off for Lattice" and an "Open settings" text button, shown only when they're off (tag `notifications-off`).
- **Daily digest card:**
  - The header holds the title and its switch: one toggleable row (`Role.Switch`, tag `digest-switch`), as today.
  - While on: "Time" with the time as a text button (tag `digest-time`, read as "Digest time, 7:00 PM"; opens today's `TimePicker` dialog). Below it, either "Pause" with two chips, "1 day" and "1 week", or, while paused, "Paused until Dec 29" (tag `paused-until`) with a "Resume" text button *(my call: today all three buttons always show)*.
  - While off: one muted line, "Once a day: the dates and people to stay in touch with that are due." The time and pause are hidden *(my call)*.
- **Check-in reminder card:** the header with its switch (tag `checkin-switch`), then the muted line "A nudge if you haven't checked in by then.", then, while on, "Time" (tag `checkin-time`).
- Pausing while the digest is off can't happen (the controls are hidden). A pause already set stays stored, so turning the digest back on shows "Paused until …" if it's still in the future.

### 4. Suggestions

- `SubPageScaffold` "Suggestions"; loading and the load error with Retry as today.
- One card:
  - The header "Suggest details" with its switch (tag `suggestions-switch`).
  - The muted sentence "Finds likes, dates and other details in an entry, to save to a person's page. It runs on this phone with Gemini Nano; nothing leaves it."
  - While on, the status as a `StatusLine` (tag `nano-status`): Checking… and Downloading N% as working, Ready as good, Not available on this phone as attention, Couldn't set up… as problem, followed by the existing "Try again" button (tag `nano-retry`).
- The status text keeps today's wording (`NanoSetupProblem` through `settings/text/SetupText.kt`).

### 5. Licences

- The same rows (name and version, licence names, the artifact id), spaced by `Spacing.item` without dividers. The licence page (`LicenceContent`) is unchanged.

## Inventory: what the screens do today, and where each goes

| Today | In the redesign |
|---|---|
| Home: "Settings" heading; rows for Tracker board, Reminders, Suggestions, Categories, Labels, Data, Licences, with fixed subtitles and dividers | Three cards; live subtitles; no dividers; footer |
| Home: Data subtitle "Backups stopped" via `backupStoppedFlow`, re-checked on resume | Kept, as a problem `StatusLine`, logic moved into the view model |
| Home: Licences row only where `LicenceSource` is bound | Kept |
| Reminders: loading, load error + Retry, scheduling-failed snackbar | Kept |
| Reminders: permission re-check on resume, the permission request, Open settings | Kept |
| Reminders: "Notifications are off" row (`notifications-off`) with Open settings | A banner card with an attention `StatusLine` |
| Reminders: digest switch (`digest-switch`) and time (`digest-time`) | Kept; time shown only while on |
| Reminders: "Pause the digest" with 1 day, 1 week, Resume always shown; "Paused until" (`paused-until`) | Pause chips or "Paused until … · Resume", one at a time |
| Reminders: check-in switch (`checkin-switch`) and time (`checkin-time`) | Kept; time shown only while on |
| Reminders: time picker dialog titled by the row's name | Kept |
| Suggestions: loading, load error + Retry, message snackbar | Kept |
| Suggestions: switch (`suggestions-switch`) with a long label | Short title plus a sentence |
| Suggestions: status (`nano-status`) and Try again (`nano-retry`) | Kept, as a `StatusLine` |
| Licences: list, a tap opens the licence page; loading; "couldn't be read" | Kept, spaced without dividers |

## Non-goals and anti-goals

- **No new settings,** no change to what any setting does, how reminders schedule, or how Nano sets up.
- **The tracker board, categories, labels, Data and Daylio import pages are separate designs;** this one only restyles their rows on the home.
- **No colour without an icon and words,** anywhere `StatusLine` is used.
- **No literal colours outside the theme:** the status tones live in `StatusColors`, like the mood colours.
- **No data changes;** the only new binding is the optional `AppInfo`.

## Constraints

- **Build from core/ui:** `SubPageScaffold`, `SectionCard`, the new `StatusLine` and `StatusColors`, `Spacing`, `LatticeIcons`.
- **Screen text in compose resources;** dates and times formatted in code: times with today's `formatMinute`. **Dates show the year only when it isn't this year** ("Dec 29", "Jan 4, 2028") *(my call)*, the person page's rule (`formatShortDate(date, today)` in features/people). Settings now needs it too, so it moves to core/ui `text/` (CLAUDE.md: a second screen's need moves a piece to core/ui), and `formatPauseDate` gives way to it. "Paused until" and "Last backup" use it.
- **Tests:** today's `RemindersContent`, `SuggestionsContent`, licences and settings tests keep passing, retargeted where needed. New tests cover:
  - `StatusColorsTest` (contrast in light and dark) and `StatusLine` (its icon per status; TalkBack reads the text);
  - `SettingsHomeViewModel`'s subtitles: each reminder state, suggestions on or off, the tracker count, label names, backups OK, stopped and off, unbound backup settings;
  - the footer version shown or hidden;
  - Reminders: the time hidden while a reminder is off; Pause chips versus "Paused until … · Resume";
  - Suggestions: each status's `StatusLine` kind.
- **One PR** fits comfortably: the core/ui pieces, the home, Reminders, Suggestions and Licences.

## Approaches considered

- **Chosen: rework the screens in place,** keeping `RemindersViewModel`, `SuggestionsViewModel` and `LicencesViewModel`; add `SettingsHomeViewModel` for the home's subtitles.
- **Keep fixed subtitles:** no new view model, but the home would keep saying what pages are, not what's set, which is the point of the redesign. Rejected.
- **Status by text colour alone:** simpler, but unreadable for colour-blind readers and in greyscale. Rejected for the icon-and-text `StatusLine`.

## Left to the builder

- The exact status tones, within the contrast test.
- Sizes within `Spacing`; the footer's spacing.
- Whether the Working spinner is drawn with `CircularProgressIndicator` or a small icon.
- Tags for new pieces (keep the old tags listed above).
