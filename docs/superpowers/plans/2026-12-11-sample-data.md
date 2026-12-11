# Debug Sample Data Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez sample_data true` fills an empty debug install with 8 weeks of made-up history through the real save code, then restarts the app.

**Architecture:** The platform-neutral seeder lives in a new KMP module, `core/sample`, which the app depends on with `debugImplementation` only, so release builds never contain it. It builds its own repositories on the app's `LatticeDatabase` and `PhotoStore`, with a `SeedClock` it moves back through the days. Photo drawing (`Bitmap`/`Canvas`), the Koin binding and the hook live in `app/src/debug`. `app/src/main` sees only a small interface, and `app/src/release` binds nothing.

**Tech Stack:** Kotlin Multiplatform, Room KMP, Koin, Android `Bitmap`.

**Spec:** `docs/superpowers/specs/2026-12-11-sample-data-design.md`

## Global Constraints

- The release build has no seeder code. Check: after `./gradlew :app:compileReleaseKotlin`, `grep -rl "SampleData\|SeedClock" app/build/tmp/kotlin-classes/release` prints nothing.
- **Clock:** no direct clock reads. `SeedClock` is anchored once to `SystemAppClock.now()`; CI's `clock-reads` job fails on `Clock.System` and similar calls anywhere else.
- **Refusal:** it refuses when the journal has any entry (`SampleDataResult.Refused`), and never deletes anything.
- **Invented data only:** made-up names and text, drawn photos, and nothing logged except counts and an exception type.
- **Mentions vs contact:** a mention never writes contact; only check-in "with" taps do.
- **Every new module** targets android, jvm, iosArm64 and iosSimulatorArm64, and has the `test` lifecycle task (copy `core/ai/build.gradle.kts`).
- **Gradle and commits:**
  - Gradle runs with `--max-workers=1`, one invocation at a time; never lint in the same invocation as assembleDebug; run `./gradlew --stop` after.
  - Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `Claude-Session: https://claude.ai/code/session_01VDLXTtbr4tNrcuRwLSgfCA`.

## Review Focus

1. **Seeding on a non-empty journal:** it must refuse and change nothing, even when only a check-in exists. Test in Task 1.
2. **Running at a time of day:** check-ins scheduled for "today" must not land in the future. A run at 06:00 must not create check-ins at 20:00 today. Test in Task 1.
3. **A device zone that isn't UTC:** every `localDate` must match its `occurredAt` in the device zone. Covered by the same zone check in Task 1's date-span test, run with a non-UTC zone.
4. **A failing `PhotoStore.add`** (a refused image): the seed still finishes, and that entry is saved without the photo. Test in Task 1.
5. **Leaking into release:** the release compile check in Task 2.

---

### Task 1: `core/sample` module: the seeder

**Files:**
- Create `core/sample/build.gradle.kts`, a copy of `core/ai`'s with `namespace = "com.lattice.core.sample"`:
  - commonMain depends on `project(":core:data")`, coroutines and kotlinx-datetime;
  - commonTest has kotlin-test and coroutines-test;
  - jvmTest needs nothing extra, since `inMemoryLatticeDatabase()` and `InMemoryPhotoStore` come from `:core:data` jvmMain.
- Modify `settings.gradle.kts`: `include(":core:sample")`.
- Create `core/sample/src/commonMain/kotlin/com/lattice/core/sample/SeedClock.kt`.
- Create `core/sample/src/commonMain/kotlin/com/lattice/core/sample/SampleData.kt`.
- Create `core/sample/src/jvmTest/kotlin/com/lattice/core/sample/SampleDataTest.kt`.

**Interfaces (produced):**
- `class SeedClock(private var current: Instant, private val zone: TimeZone) : AppClock`, with `fun set(at: Instant)`.
- `sealed interface SampleDataResult`, with these cases:
  - `data class Added(val entries: Int, val checkIns: Int, val people: Int, val photos: Int)`;
  - `data object Refused`.
- `suspend fun seedSampleData(db: LatticeDatabase, photoStore: PhotoStore, now: Instant, zone: TimeZone, image: (index: Int) -> ByteArray, seed: Long = 20261211L, days: Int = 56): SampleDataResult`.
  - It throws on a failed save, except a refused photo, which only drops that photo.
  - It builds `JournalRepository(db, clock, photoStore)`, `PeopleRepository(db, journal, clock)`, `PersonMemoryRepository(db, clock)`, `RelationshipRepository(db)` and `ReminderRepository(db, clock)` on one `SeedClock`. Check each constructor's real parameter list.
  - Content and patterns: see the spec's Design.
  - Check-ins go through `saveCheckIn` with `clock.set(...)` before each call. Entries go through `saveEntry(null, EntryDraft(..., occurredAt = t, photos = ...))`, also with `clock.set(t)`.
  - Times on the last day must be at or before `now`.

- [ ] **Step 1: Write the failing tests** in `SampleDataTest`. Seed `inMemoryLatticeDatabase()` and `InMemoryPhotoStore()`, with `now = Instant.parse("2026-12-11T06:00:00Z")`, `zone = TimeZone.of("America/Chicago")`, and `image = { byteArrayOf(it.toByte()) }`.
  - `fillsEightWeeks`:
    - the result is `Added` with entries ≥ 20, check-ins ≥ 56, people ≥ 6 and photos ≥ 12;
    - the oldest `localDate` is 55 days before today and the newest is today, both in the zone;
    - every row's `localDate` equals its `occurredAt` converted in the zone;
    - no `occurredAt` is after `now`.
  - `backdatesCheckIns`: at least 40 distinct `localDate`s among check-ins.
  - `mentionsAreNotContact`: for some entry with an `@handle` in its text, `entry_mentions` has a row and `entry_contacts` has none for that entry. At least one check-in has an `entry_contacts` row.
  - `sameSeedSameJournal`: seed two fresh databases with the same arguments. The entry texts, times and moods are equal, ordered by `occurred_at`.
  - `refusesWhenNotEmpty`: save one check-in first. The result is `Refused` and the entry count is still 1.
  - `aRefusedPhotoIsSkipped`: with a `PhotoStore` whose `add` returns `DataResult.Error` for index 0's bytes, the result is `Added` and the photo count is one less than the default run's.
  - `memoryIsFilled`:
    - at least one person date falls 3–5 days after today;
    - gifts exist in at least two statuses;
    - at least one person link;
    - stay-in-touch on two people;
    - a custom relationship label exists.
- [ ] **Step 2: Run them.** `./gradlew --max-workers=1 :core:sample:jvmTest`. Expected: compile FAILS, because `seedSampleData` is undefined.
- [ ] **Step 3: Implement** `SeedClock` and `seedSampleData` as described.
- [ ] **Step 4: Run them again.** `./gradlew --max-workers=1 :core:sample:jvmTest :core:sample:compileCommonMainKotlinMetadata`. Expected: PASS.
- [ ] **Step 5: Extend the verification.** Add `:core:sample:jvmTest :core:sample:compileCommonMainKotlinMetadata` to CLAUDE.md's verification command, and add the module line `core/sample/  KMP: debug-only sample-data seeder (seedSampleData, SeedClock); app depends on it with debugImplementation`.
- [ ] **Step 6: Commit.** `feat(sample): debug sample-data seeder`.

### Task 2: App hook (debug only)

**Files:**
- Create `app/src/main/kotlin/com/lattice/debug/SampleDataHook.kt`: `fun interface SampleDataHook { suspend fun run(): String }`. It returns the toast text.
- Create `app/src/debug/kotlin/com/lattice/debug/DebugModules.kt`:
  - `val debugModules: List<Module>`, binding `single<SampleDataHook> { AndroidSampleDataHook(get(), get()) }`;
  - `AndroidSampleDataHook(db: LatticeDatabase, photoStore: PhotoStore)` calls `seedSampleData(db, photoStore, SystemAppClock.now(), SystemAppClock.timeZone(), ::drawPhoto)` on `Dispatchers.IO`;
  - `drawPhoto(index: Int): ByteArray` draws a 1600×1200 `Bitmap` (a gradient and circles, colors from `index`) and compresses it to JPEG at 85;
  - toast text: `"Sample data added: N entries, M check-ins"`, `"Sample data needs an empty journal: clear the app's data first"` or `"Sample data failed"`.
- Create `app/src/release/kotlin/com/lattice/debug/DebugModules.kt`: `val debugModules: List<Module> = emptyList()`.
- Modify `app/build.gradle.kts`: `debugImplementation(project(":core:sample"))`.
- Modify `app/src/main/kotlin/com/lattice/LatticeApp.kt`: `modules(allModules + debugModules)`.
- Modify `app/src/main/kotlin/com/lattice/MainActivity.kt`, in `runDebugHooks` (already guarded by `BuildConfig.DEBUG`):
  - on `sample_data`, look up `getKoin().getOrNull<SampleDataHook>()`;
  - launch it in `lifecycleScope`, show a `Toast` with the returned text;
  - if it added data, call `LatticeDatabase.closeAndReset()` and `restartProcess()`;
  - update the KDoc listing the hooks.
- Modify `CLAUDE.md`: add the hook to the debug-hook sentences.

- [ ] **Step 1: Build.** Run `./gradlew --max-workers=1 :app:assembleDebug`, then `:app:compileReleaseKotlin` on its own. Expected: both pass.
- [ ] **Step 2: Release check.** `grep -rl "SampleData\|SeedClock\|seedSampleData" app/build/tmp/kotlin-classes/release` prints nothing. `SampleDataHook` is a main interface, so exclude exactly that class file if it shows up and confirm nothing else does.
- [ ] **Step 3: Device smoke on the S10** (R58M41QQW2E, free to drive):
  - install the debug APK and launch it once;
  - run the hook;
  - expect the toast, a restart, a timeline with 8 weeks, a person page with facts and dates, and photos in an entry;
  - run the hook again: expect the "needs an empty journal" toast and no change.
- [ ] **Step 4: Run the full verification** from CLAUDE.md (tests list, then lint alone, then assembleDebug alone, then the permission check, then `./gradlew --stop`). Expected: all pass.
- [ ] **Step 5: Commit.** `feat(app): sample_data debug hook`.

After both tasks: one whole-branch review on opus (never Fable), then push and open the PR.
