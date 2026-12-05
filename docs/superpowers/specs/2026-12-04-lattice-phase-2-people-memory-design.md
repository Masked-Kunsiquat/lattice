# Lattice Phase 2: people memory (design)

Status: approved by the owner on 2026-12-04. Parent spec: `docs/superpowers/specs/2026-12-04-lattice-design.md`. Its goals, anti-goals and constraints all still apply. This document covers only Phase 2.

## Intent

A person's page should remember things, so that before seeing Sam you can glance at it and know:
- what's going on with them;
- what they like;
- which dates are coming up;
- what you've given them before.

Phase 1's page lists only the entries you were *with* them and the entries that *mention* them. Phase 2 makes the page a memory, keeps that memory up to date without effort, and adds gentle reminders to stay in touch.

The owner will start entering real data once this phase is stable. Phase 2 is the first phase that changes the database schema of a released build.

## Goals

- **Details on a person's page.** They can be typed straight onto the page or captured from an entry. A captured detail links back to its source entry.
- **Categories.** The built-in categories are a small set. The owner can add their own, rename them, reorder them and hide them. The app starts small, and the owner can add as much as they like (the Daylio approach).
- **Dates.** A date repeats yearly (birthdays, anniversaries) or happens once. Dates drive reminders.
- **Gifts.** A gift moves from Idea to Bought to Given. It can have an occasion. Gifts already given become history.
- **Relationships.** Each person carries labels for what they are to you, and people can be linked to each other ("Jo is Sam's mom").
- **Stay in touch.** Each person can have an optional "every N weeks". It is reset only by an explicit "with".
- **Notifications.** One daily digest, plus an optional separate daily check-in reminder. Everything can be snoozed or turned off.
- **Nano suggestions.** Gemini Nano, where available, suggests details from an entry. Every feature also works without it.

## Non-goals (Phase 2)

- Insights, such as mood around a person or "days with family tend to go with". That is Phase 3.
- Contact import, phone or email fields, and syncing with the system Contacts app.
- Exact-time alarms. Reminders for a time within a day.
- Nano running in the background, or scanning old entries in bulk.
- Photos of people.

## Anti-goals (carried over and sharpened)

- **A mention is never contact.** Only a "with" tap resets stay-in-touch. Writing about Sam never does.
- **Nothing is saved to a person without a tap.** Nano suggestions are proposals. Each one needs its own explicit save.
- **Nano never writes facts.** A suggestion is a sentence (or part of one) from the owner's own entry. Nano may shorten it and pick a category, but the text must come from the entry. Anything Nano returns that does not trace back to the entry is dropped.
- **No judgements about people**, whether as a score, as a "vibe", or in notifications. Old Lattice's `vibeScore` does not come back.
- **No nagging.**
  - Nothing is on by default except birthday heads-ups. These are part of the digest, which the owner turns on.
  - Days with nothing to say send nothing.
  - There is at most one digest a day.

## Constraints

- Everything from the parent spec and CLAUDE.md:
  - AppClock is the only clock.
  - Repositories return DataResult.
  - Destructive actions are confirmed with an AlertDialog.
  - Copy never says "causes".
  - No network.
- **Schema change rules:**
  - `LatticeDatabase` goes to version 2, with a written migration and a committed `2.json` schema.
  - The migration is tested from the committed `1.json`, on JVM and on the device test.
  - `BACKUP_FORMAT_VERSION` goes to 2.
  - The decoder still imports version 1 files, with the new tables empty.
  - Exports always write version 2.
- **Testing:**
  - There is no emulator.
  - Verification is JVM unit tests plus headless Compose UI tests on the desktop (`jvm`) target.
  - Instrumented tests run on the owner's phone only when the owner chooses: once, at the end of the phase, as one batched smoke test.
- **Builds and devices:**
  - The debug build installs as a separate app: `applicationIdSuffix = ".debug"`, labelled "Lattice debug". Testing on the owner's phone never touches the real app's data.
  - The owner's phone (Galaxy S25 Ultra) has Nano. Nano is only ever exercised on that phone, in the debug app.
- **Before Phase 2 code:** issues #1, #2 and #3 (key-loss recovery edge cases) are fixed first, on their own branch and PR.
- **The `.debug` application-id suffix ships in that same PR.**
  - `res/xml/shortcuts.xml`'s `targetPackage` must follow the build's application id.
  - The `adb` commands in CLAUDE.md need updating.
  - Key-loss recovery stays per app, since each app has its own Keystore alias.
  - The debug app starts empty, and any test data in it is disposable.

## Approaches (decided)

- **Digest scheduling: WorkManager one-shot work (chosen).**
  - The digest runs at the owner's chosen time and then enqueues the next run.
  - It is re-enqueued on boot, on time or time-zone change, and whenever the settings change.
  - It may arrive minutes late, which is acceptable.
  - It needs no exact-alarm permission. Exact alarms were rejected: Android 14+ gates them behind a restricted permission, and a digest gains nothing from minute precision.
- **Nano timing: after saving an entry that mentions or is "with" someone, plus a "Find details" action on any entry (chosen).**
  - The button-only option was rejected: capture would rarely happen.
  - Background scanning is impossible, because Nano is foreground-only.
- **Nano code: copy hangr's on-device AI layer now (chosen).**
  - The copy is marked as copied from hangr, and merges into a shared `core/ai` module in Phase 5, when hangr joins this repo.
  - Moving hangr in now was rejected: it is a phase of work done only to avoid copying about 300 lines.
  - A published shared library was rejected as overhead for one owner.
- **Storage: separate tables for dates and gifts; one table for notes, likes and custom categories (chosen).**
  - A single generic "detail" table was rejected. Dates and gifts have their own fields and behaviour, and they would end up as nullable columns full of special cases.

## The design

### Person page

The sections, in order:
1. Dates.
2. The note-like categories in the owner's order.
3. Gift ideas.
4. Relationships.
5. Stay in touch.
6. The existing With / Mentioned tabs.

Every section has its own "+ Add". Empty sections show only a one-line "+ Add …" row, and hidden categories do not show at all.

```
Sam                                   ✎
Family · Friend          Jo (mom) ›  Alex (partner) ›
─────────────────────────────────────────
Dates                              + Add
  🎂 Birthday · Mar 14 (in 99 days)
Notes                              + Add
  Started a new job at the bakery
     from your entry · Dec 4 ›
Likes                              + Add
  Spicy food, old horror films
Gifts                              + Add
  Idea · That cookbook · Birthday
  Given · Board game · Christmas 2026
Stay in touch: every 3 weeks · last with Nov 28
─────────────────────────────────────────
[ With ]  [ Mentioned ]
```

### Details (notes, likes, custom categories)

- A detail has:
  - a category;
  - its text;
  - an optional source entry;
  - created and updated times.
- The detail keeps **its own copy of the text**. Editing or deleting the source entry never changes or removes the detail. If the source entry is deleted, the link becomes null and the detail stays.
- **Categories:**
  - The built-ins are Notes, Likes and Dislikes. They can be renamed and hidden, but not deleted.
  - The owner can add custom categories, rename and reorder them, and delete them.
  - Deleting a custom category that still has details asks for confirmation and deletes its details.
- Only items in **Dates** create reminders. Other categories have no date field.

### Dates

- A date has:
  - a label (Birthday, Anniversary or free text);
  - a month and day;
  - an optional year (a birthday without a known year is fine);
  - a kind: yearly or once.
- Each date also has a heads-up setting:
  - Birthdays default to 3 days before.
  - Other dates default to the day itself.
  - The setting can be changed or turned off per date.
- Feb 29 yearly dates fall on Feb 28 in non-leap years.
- **Heads-up window (my call):**
  - A date shows in every digest from its heads-up day through the day itself.
  - A digest missed because the phone was off, the permission was missing or the date was snoozed does not lose the reminder.
  - Because it's a window rather than one exact day, no "already notified" record is needed.
- "In N days" and ages come from `AppClock.today()`.

### Gifts

- A gift has:
  - its text;
  - an optional occasion: Birthday, Anniversary, Christmas, Just because, or free text;
  - a status: Idea, Bought or Given.
- Moving to Bought or Given stamps that date. The stamped date can be edited, or cleared to "date unknown".
- Given gifts are the **history**. They show under Gifts, newest first, below the open ideas.
- Adding a new idea shows a quiet "You've given Sam: …" hint when earlier gifts exist.
- A birthday heads-up includes that person's open ideas.

### Relationships

- **Labels: what they are to you.**
  - The built-ins are Family, Friend and Work. The owner can add more.
  - A person can have several labels.
  - The people list can filter by label.
- **Links: person to person.**
  - A link joins two people and carries a free-text label for each direction, e.g. "mom" / "child", or "partner" / "partner". Suggestions are offered, but the text is free.
  - A link shows on both pages, and each name is tappable.
  - Deleting a person removes their links.

### Stay in touch

- Stay in touch is set per person: off, or every N weeks (1–52).
- It is due when the last explicit "with" (an `entry_contacts` row) is older than N weeks. If there has never been one, it is due when the time since the setting was turned on exceeds N weeks.
- It is never reset by a mention.
- "Last with" is the source entry's `occurredAt` local date, not the time the row was saved, so backdated check-ins count correctly.
- The nudge text shows the person's most recently added detail as a conversation opener.
- **Repeat (owner's choice):** a due nudge is in the digest on the day it becomes due, then once every 7 days after that, until a "with" resets it or it is snoozed. Between those days it shows in the Today list without notifying.

### Notifications

**Daily digest**
- The digest is off until the owner turns it on in Settings. The default time is 19:00.
- It is one notification per day. It includes:
  - dates due today;
  - heads-ups for upcoming dates;
  - stay-in-touch nudges that are due.
- If there is nothing to say, nothing is sent.
- Tapping it opens a Today list. Each row opens its person.

**Snoozing and stopping**
- Each item can be snoozed until tomorrow or for 1 week, from the Today list and from the notification's actions. Snoozing an item affects only that item.
- **Pause the digest** (1 day or 1 week, in Settings):
  - It is a single DataStore date, and it holds back everything, including items that become due during the pause.
  - Reminders use windows, so items still in their window come back afterwards.
- "Stop for Sam" (turn stay-in-touch off) is on the person's page.

**Check-in reminder**
- The check-in reminder is separate and off by default, with its own time.
- It is skipped on days that already have any entry dated that day, whether a check-in or a long entry (my call).

**Permission**
- On Android 13+, the notification permission is requested when the owner first turns either notification on, not at app start.
- If the permission is refused, the setting shows how to enable it, and the scheduled work does nothing.

### Nano suggestions

**When suggestions appear**
- Saving an entry that mentions or is "with" known people shows a dismissible "Details for Sam?" card under the saved entry, with 0–3 suggestions per person.
- Each suggestion shows its text and a proposed category. The owner can tap Save, edit before saving, or change the category.
- A suggestion can target Notes, Likes, Dislikes, a custom category, or Gifts as an idea. **Dates are not suggested** in Phase 2: parsing dates out of free text is error-prone, and a wrong reminder is worse than none.
- "Find details" on any entry runs the same flow on demand.

**Entry read view (owner's choice)**
- Tapping an entry on the timeline now opens a read-only view of it, with ✎ to open the editor. Today it opens straight into the editor.
- The read view is where text can be selected for "Save to…", where "Find details" lives, and where the "Details for Sam?" card shows after a save.
- Saving in the editor returns to the read view of that entry.

**Without Nano (always available)**
- In the entry read view, the owner selects text, then picks "Save to…", then a person, then a category.
- This path is fully built and tested first.

**Nano status**
- Nano status lives in Settings: Checking, Downloading %, Ready, Not supported, or Failed with a reason.
- It uses hangr's init flow and error reasons.
- The model downloads only when the owner turns suggestions on.

**Grounding**
- The prompt gives Nano the entry split into numbered sentences, the person's name, and the category list.
- Nano returns sentence indices, an optional shortened wording, and a category, as structured output with a plain-text fallback.
- A suggestion is kept only if:
  - its sentence index exists;
  - its shortened text's words all appear in that sentence (case-insensitive);
  - its category exists.
- Everything else is dropped silently.

**Failures**
- Failures (busy, quota, needs update) show hangr's plain-English reasons in the card, never raw exception text.
- A failure never blocks saving the entry.

### Data model (version 2)

New tables:
- `detail_categories`: id, name, builtin key (nullable), sort order, hidden.
- `person_details`: id, person_id, category_id, text, source_entry_id (nullable, SET NULL on delete), created_at, updated_at.
- `person_dates`: id, person_id, label, month, day, year (nullable), repeats_yearly, heads_up_days (nullable = off), created_at.
- `gifts`: id, person_id, text, occasion (nullable), status, bought_on (nullable), given_on (nullable), created_at, updated_at.
- `relationship_labels`: id, name, builtin key (nullable), sort order. Plus the join table `person_labels` (person_id, label_id).
- `person_links`: id, person_a, person_b, label_a_to_b, label_b_to_a.
- `stay_in_touch`: person_id (PK), every_weeks, enabled_at.
- `snoozes`: item key (e.g. `date:12`, `touch:4`), until (local date).
  - Snoozes are not exported in backups.
  - When the digest runs, it sweeps out rows whose item no longer exists or whose date has passed.

Rules for these tables:
- Person-owned rows CASCADE when the person is deleted.
- The migration from v1 to v2 creates the tables and seeds the built-in categories and labels.
- Phase 1 data is untouched.
- The backup document v2 adds every new table. Decode validates references, as in v1.

Notification and Nano settings (times, on/off, Nano enabled) live in DataStore, not the database. They are not part of the backup.

### Code layout

- `features/journal`: the entry read view (text selection, "Save to…", "Find details", the suggestion card) and the timeline tap now opening it.
- `features/people`: the page sections, dialogs, categories and labels screens, and the Today list.
- `core/data`: new entities, DAOs, the migration, repositories (`PersonMemoryRepository` or split, left to the plan), and the backup changes.
- `core/ai` (new, KMP):
  - copied from hangr: the `NanoInitializer` interface, `NanoInitResult`, `OnDeviceAiException` and its reasons;
  - Lattice's own: the `DetailSuggester` interface, a fake for tests, and the grounding filter (pure and tested).
- `app` (Android only):
  - the ML Kit implementation, copied from hangr: `GenAiErrors`, the structured-output fallback, `MlKitNanoInferenceEngine`;
  - the WorkManager digest and reminder workers and the boot receiver.
- The ML Kit versions are hangr's: `genai-prompt 1.0.0-beta5`, `genai-schema-compiler 1.0.0-alpha2`.

## Testing

- **JVM unit tests** cover:
  - repositories;
  - the migration from the committed 1.json;
  - the backup round trip for v2 and the v1 import;
  - digest content for a fixed AppClock: birthdays across year end, Feb 29, the heads-up window, stay-in-touch due and not due, the weekly repeat of a due nudge, snoozes, the empty day;
  - the grounding filter, which drops invented text, bad indices and unknown categories;
  - suggestion flows against the fake `DetailSuggester`.
- **Headless Compose UI tests** (jvm target) cover:
  - the person page sections;
  - the entry read view: ✎ to edit, "Save to…" from a selection;
  - adding, editing and deleting each kind;
  - the gift status steps;
  - the delete confirmations;
  - the suggestion card's save, edit and dismiss.
- **One batched phone smoke test** in the debug app at the end:
  - the migration on a real encrypted v1 database;
  - the digest arriving;
  - the notification permission flow;
  - Nano download, suggestions on real text, and the failure messages.

## Left to the builder

- Screen layouts beyond the sketch.
- Exact copy, within the copy rules.
- The repository split.
- The digest's wording and grouping.
- The suggestion card's styling.
- Nano prompt wording, within the grounding rules.
- Retry behaviour for the digest worker.
- Whether the Today list is its own destination or a sheet.

## Owner decisions this spec records

- A detail links back to its source entry but keeps its own text.
- Manual entry on the person page is the primary path.
- Categories: the built-ins plus custom ones (Daylio-style freedom).
- Gifts have occasions beyond birthdays, Idea → Bought → Given, and history.
- Relationships are both labels for what they are to you and links between people.
- Snooze is everywhere. Nothing nags.
- Nano is included and tested only on the owner's phone in the debug app. There is no emulator.
- The Nano layer is copied from hangr now and shared in Phase 5.
- A new read-only entry view holds "Save to…", "Find details" and the suggestion card; ✎ opens the editor.
- A due stay-in-touch nudge notifies once, then weekly until resolved or snoozed.

## My calls (the owner should check)

- One daily digest at a fixed time, default 19:00, off until turned on. Quiet hours were rejected as unpredictable.
- The birthday heads-up defaults to 3 days. Only Dates trigger reminders.
- Nano never suggests dates in Phase 2.
- Feb 29 yearly dates show on Feb 28 in non-leap years.
- Notification settings are not part of the backup.
- The debug build is a separate app (`.debug`), shipped in the #1–#3 fix PR along with the shortcut's `targetPackage`.
- A heads-up shows daily from the heads-up day through the date itself, so a missed day loses nothing.
- "Last with" uses the entry's own date.
- Pause the digest holds back everything, including items that come due during the pause.
- Snoozes are not backed up, and stale ones are swept.
- The check-in reminder is skipped if any entry exists that day.
