# Debug sample data (design)

Status: approved by the owner 2026-12-11. Size: small change, one PR.

## Why

Every smoke test starts from an empty debug install, and the flatten (PR #34) wiped both test phones. Typing entries over adb is slow and thin. A one-command fill gives each smoke test a realistic journal. Because it covers weeks of history, the coming Insights work also has real data to read.

## Goals

- `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez sample_data true` fills an empty debug install with 8 weeks of made-up history, then restarts the app so every screen shows it.
- Everything is saved through the app's real save code, so the rows are exactly the ones the app writes: mentions, contexts, tracker events, contacts and stored, encrypted photos.
- Each run makes the same journal, from a fixed random seed.

## Non-goals and anti-goals

- **Never in a release build.** The code lives only in the `app/src/debug` source set, and the release build doesn't contain it.
- **Never wipes or mixes.** It refuses to run when the journal already has any entry. To re-seed, clear the app's data first.
- **No real data.** No real photos (they are drawn on the device) and no real names or text. Nothing is logged beyond counts.
- **No new UI.**
- **No causal copy.** The data has patterns built in, but no copy claims cause and effect.

## Approaches

1. **The real save code with a seeding clock (chosen).** The hook builds its own `JournalRepository`, `PeopleRepository`, `PersonMemoryRepository`, `RelationshipRepository` and `ReminderRepository` on the app's database and `PhotoStore`. They get a clock the seeder moves back through the 8 weeks, so check-ins (which always save at "now") land on past days. Faithful, at the cost of a little wiring per repository.
2. **Build a BackupDocument and `replaceAll` it.** Every date is possible, but the generator would have to derive mentions and contexts itself, and those can drift from what the app makes. Rejected.
3. **A host script that writes an export zip and imports it.** Duplicates the parsing in Python and is slower per run. Rejected.

## Design

- **Clock:** `SeedClock : AppClock`, which returns a settable instant in the device zone. It is anchored once to `SystemAppClock.now()`, so the AppClock rule holds and nothing reads the system time directly.
- **Wiring:**
  - `MainActivity.runDebugHooks` handles `sample_data` beside `backup_now` and `digest_now`.
  - It reaches the seeder through a small seam: an interface in `main` with a debug implementation bound by a debug-only Koin module, and nothing in release. The exact shape is the builder's call, as long as release contains no seeder code.
  - The seeder runs off the main thread, then calls the existing restart (`LatticeDatabase.closeAndReset()` and a process restart), the same path an import uses.
- **Content:** 8 weeks ending today; all names, handles and text invented.
  - **People:** about 8, with handles. Relationship labels on most (built-ins plus one custom). Facts in the built-in categories. A birthday on one person 3–5 days ahead, so the Today digest has something. A few gifts (idea, bought, given). Two links between people. Stay in touch on two people, one of them overdue.
  - **Check-ins:** 1–3 a day at plausible times. Each has a mood (valence and energy) and board tracker taps (sleep as a value, coffee as a count, exercise, walk, outside and others as toggles). Some have "with" taps, the only way to write contact.
  - **Entries:** a few a week, with @mentions (a mention is never contact), `+context` words, `#tracker` tokens and some mood. About 12 carry 1–3 photos.
  - **Photos:** generated on the device with `Bitmap` and `Canvas` (gradients and shapes), compressed to JPEG and passed to `PhotoStore.add`.
  - **Patterns:** more sleep goes with higher valence, exercise days with higher energy, and contact with some people with better mood. Each pattern sits on top of random noise.
- **Determinism:** one `Random(seed)` drives every choice, with dates relative to "today". The same `now`, zone, seed and starting state give the same journal (a later time on the same day can include more of today's writes).
- **Errors:** a failed save stops the run. The hook shows a short toast ("Sample data failed" or "Sample data added: N entries") and logs only the counts and the exception type. A partial run is left in place and the user clears the app's data, which is acceptable for a debug tool.
- **Docs:** CLAUDE.md lists the new debug hook beside the other two.

## Left to the builder

- The exact names, texts and counts, within the ranges above.
- The seam's shape (interface plus a debug Koin module, or a debug-only source file), as long as release contains no seeder code.
- **Tests:** a JVM test that seeds an in-memory database with a fake `PhotoStore` and checks the counts, the date span, at least one backdated check-in, mentions written without contact, and the same output for the same seed. The seeder's core should therefore be platform-neutral (in `app/src/debug` or a testable function), with only the photo drawing Android-specific.
