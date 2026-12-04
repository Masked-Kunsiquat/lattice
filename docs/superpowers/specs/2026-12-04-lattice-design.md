# Lattice: design

Status: approved by the owner, 2026-12-04. It goes into the new repo as `docs/superpowers/specs/2026-12-04-lattice-design.md`.

## Intent

Lattice replaces Daylio for its owner. It is a private, phone-first journal for the whole day:
- quick check-ins of a few seconds;
- longer entries when there is more to say;
- a memory for the people in your life.

What makes it worth keeping is seeing patterns over months: which people, activities and habits go with good days. Later this includes sleep and steps (Health Connect), what you wore (hangr) and what you watched (MediaTracker).

It blends three apps the owner used or admired:
- **Daylio:** speed. A check-in is a few taps, and the stats show what goes with good moods.
- **Nomie:** writing is tracking. `@person`, `#tracker(value)` and `+context` in a note are the data, and boards of one-tap trackers cover the quick cases.
- **Monica:** each person has a memory (details they told you, dates, gift ideas), and you get stay-in-touch nudges.

The old Lattice (CBT reframing with on-device Gemma) is dropped. Its repo is archived, and nothing is migrated because it held only test data.

## Goals
- A mood check-in in under 5 seconds, so it happens every day. Every insight depends on it.
- Long entries that link people, trackers and context through their text.
- People pages that remember details and dates, with nudges to reach out.
- Honest insights: what tends to go with better or worse days, with how sure that is.
- Sharing data with hangr and MediaTracker automatically, with no export or import.

## Non-goals (for now)
- CBT, reframing and diagnosing thinking traps.
- Cloud sync, accounts and any server.
- A neural-network insights model. One person's few hundred days a year suit simple statistics. Revisit when there are years of combined data.
- Merging the apps into one. They stay separate, sharing a repo, data and the insights screen.

## Anti-goals (it fails if these happen, even when the code works)
- **Inferring contact from a mention.** Writing about Sam must never count as seeing Sam.
- **Saving to a person without the owner's OK.** A model's guess about a real person never writes to their page unconfirmed.
- **Overclaiming insights.** No "causes" and no claims from a handful of days. Nothing is surfaced that would not survive the owner's own common sense.
- **A check-in so slow it gets skipped.**
- **Pushing person-level mood judgements as notifications**, such as "Sam drains you". The mood-around-a-person number lives only on that person's page.

## Constraints
- Same stack and conventions as hangr:
  - Kotlin Multiplatform (Android, plus an iOS compile check);
  - Compose Multiplatform, Room KMP, Koin and Kermit;
  - an injectable clock;
  - one verification command before each PR, and CI.
- Everything local. The database is encrypted, because this is the most personal data of the three apps.
- On-device AI is optional. Nano (where available) only suggests; every feature has a path without it, because the test phone has no Nano.
- Cross-app reads are allowed only for apps signed with the owner's key.

## Approaches considered
1. **A new repo with Lattice only, built on hangr's patterns; hangr moves in when the shared insights screen is built.** Chosen: it gets Lattice usable soonest. The cost is copying a few building blocks (theme, database setup) until the move.
2. **A new repo with both apps from day one.** Rejected for now: it needs a migration project first (CI, per-app release tags, issue transfer) before anything is usable.
3. **Lattice as a second app in the closet repo.** Rejected: the repo is hangr-branded and the owner prefers not to rename it.

Evolving the old Lattice code was ruled out. It is Android-only, on a different stack, and built around CBT.

## The design, as decided

### Check-in (the core)
- **Mood:** five faces, one tap.
- **Energy:** three steps (low, OK, high), shown by default and skippable. It distinguishes tense from tired, and is the axis most likely to track sleep and steps.
- **Activities:** a board of one-tap trackers, Nomie/Daylio style. A tracker can carry a value, as in `#sleep(7)` or `#coffee(2)`.
- **Who were you with?** A row of people, each tapped optionally with how: in person, call or messages. This is the only thing that counts as contact.
- **An optional short note.**
- **Frequency:** as many check-ins a day as wanted, each timestamped. Daily views roll them up.
- **Storage:** mood as two numbers, valence and energy. Faces and energy steps map to fixed points, so every input mode feeds the same data.

### Entries (long form)
- Free text. `@person`, `#tracker(value)`, `+context` and a place token are parsed out of the text, as in Nomie. The text is the source of truth.
- Optionally the full mood grid (valence × energy). It is the same two numbers.
- `@person` in text links the entry to the person's page. It is a reference, never contact.

### People
- **Page:** details they told you, important dates, gift ideas, every entry and check-in with them, and the mood around them (private to this page).
- **Detail capture.** It happens mostly while writing about the day:
  - On saving an entry that mentions someone, Nano (if present) proposes details ("Sam started a new job") as "Save to Sam?" suggestions.
  - Without Nano: select text, then "Save to Sam".
  - Nothing saves without confirmation.
- **Dates:** a dated detail can become a reminder. Birthdays repeat yearly.
- **Stay in touch:** each person can have "every N weeks", reset only by an explicit "with" in a check-in.
  - When the time is up, a nudge shows the last saved detail as a conversation opener.
  - Nano may offer a "Were you with Sam today?" chip for an entry that reads that way. The owner confirms it.

### Insights
- **The owner's own questions first:** am I happier on days I see certain people, and which activities go with better or worse mood and energy?
- **Rules:**
  - a minimum number of days on each side before any claim;
  - the effect size and an uncertainty band are shown;
  - a correction for testing many pairs;
  - wording of "tends to go with" only.
- **Daylio-style basics:** a mood calendar (year in pixels), weekly and monthly trends, and the best day of the week.
- **Health Connect (later phase):** sleep, steps, heart rate and exercise, each read only with its own permission, joined by day.

### Sharing with hangr and MediaTracker (later phase)
- Each app exposes **daily facts**: per day, a list of tagged facts with optional values, using the same shape as a Nomie tag. For example, hangr gives `#outfit` plus item tags, and MediaTracker gives `#watched(show)`.
- Exposure is through a read-only ContentProvider behind a **signature-level permission**. Apps signed with the owner's key read it with no prompt, and every other app is refused.
  - All apps are distributed from GitHub releases, signed with the owner's key; the owner has no F-Droid plans. F-Droid would re-sign them and break the connection.
- **The insights screen** is a shared module shown in every app. Sections for absent apps are hidden.
- **Lattice's journal text and people details are never exposed.** Lattice exposes only its own daily facts (mood, energy, activities, who you were with), and only if the owner turns that on.

### Data safety
- Local export and import of everything to one file, plus an automatic local backup. Daylio users complain that its backups are clunky.

## Phases (each its own spec and plan)
1. The repo, CI and skeleton. Check-ins (mood, energy, trackers, people, note), entries with token parsing, and the people list and pages. Export and import.
2. People memory: detail capture (manual and Nano), dates and reminders, stay-in-touch nudges. A daily check-in reminder.
3. Insights v1: calendar, trends, and people and activity effects under the rules above.
4. Health Connect.
5. Cross-app: hangr moves into the repo, daily facts in both apps, and the shared insights screen. Then MediaTracker.

## My calls (the owner should check)
- **Name masking is dropped.** Old Lattice replaced names with placeholders because text could reach a cloud model. With nothing leaving the phone and an encrypted database, masking only added complexity (old issues #18 and #25).
- **Energy has three steps, not five,** to keep the tap quick. The two-number storage allows changing this later.
- **Several check-ins a day, timestamped,** rather than one per day as in Daylio. You said "all of the above".
- **The encrypted database uses SQLCipher, as old Lattice did,** subject to it working with Room KMP. Otherwise it uses the closest supported equivalent.

## Left to the builder
The schema, screen layouts, the default tracker set, the exact statistics (with the honesty rules above as requirements), notification timing, and the ContentProvider URI shape.
